package com.example.qrscanner.viewmodel

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.qrscanner.camera.DetectedQrBox
import com.example.qrscanner.camera.QrFrameAnalysis
import com.example.qrscanner.data.preferences.AppPreferencesRepository
import com.example.qrscanner.data.repository.DuplicatePersonException
import com.example.qrscanner.data.repository.PersonRepository
import com.example.qrscanner.domain.model.DocumentLayoutMode
import com.example.qrscanner.domain.model.ParsedQrData
import com.example.qrscanner.domain.model.Person
import com.example.qrscanner.scanner.DocumentProcessResult
import com.example.qrscanner.scanner.DocumentProcessor
import com.example.qrscanner.scanner.NormalizedCropRect
import com.example.qrscanner.scanner.PhotographExtractionService
import com.example.qrscanner.scanner.PortraitExtractionResult
import com.example.qrscanner.scanner.QRParser
import com.example.qrscanner.scanner.QrParseResult
import com.example.qrscanner.scanner.QrValidationError
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface ScannerError {
    data class InvalidQr(val error: QrValidationError, val detail: String) : ScannerError
    data object DuplicateInSession : ScannerError
    data class DuplicateInDatabase(val existingPerson: Person) : ScannerError
    data object MultipleQrCodes : ScannerError
    data object CaptureFailed : ScannerError
}

sealed interface ScannerStage {
    data object Scanning : ScannerStage
    data object Processing : ScannerStage
    data class Confirmation(
        val parsedQrData: ParsedQrData,
        val extraction: PortraitExtractionResult,
        val firstName: String,
        val lastName: String,
        val dateOfBirth: String,
        val isSaving: Boolean = false,
        val hasValidationError: Boolean = false,
    ) : ScannerStage

    data class ManualCrop(
        val parsedQrData: ParsedQrData,
        val extraction: PortraitExtractionResult,
        val firstName: String,
        val lastName: String,
        val dateOfBirth: String,
        val cropRect: NormalizedCropRect,
    ) : ScannerStage
}

data class ScannerUiState(
    val stage: ScannerStage = ScannerStage.Scanning,
    val torchEnabled: Boolean = false,
    val isLowLight: Boolean = false,
    val activeQrOverlay: DetectedQrBox? = null,
    val error: ScannerError? = null,
)

sealed interface ScannerEvent {
    data object TriggerHighResCapture : ScannerEvent
    data object RegistrationSaved : ScannerEvent
}

class ScannerViewModel(
    private val personRepository: PersonRepository,
    private val preferencesRepository: AppPreferencesRepository,
    private val qrParser: QRParser,
    private val documentProcessor: DocumentProcessor,
    private val photographExtractionService: PhotographExtractionService,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ScannerUiState())
    val uiState: StateFlow<ScannerUiState> = _uiState.asStateFlow()

    val layoutMode: StateFlow<DocumentLayoutMode> = preferencesRepository.documentLayoutMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DocumentLayoutMode.AUTO)

    private val _events = Channel<ScannerEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    private val sessionRegisteredPayloads = mutableSetOf<String>()
    private var pendingQrData: ParsedQrData? = null
    private var pendingQrBox: NormalizedCropRect? = null
    private var captureInProgress = false
    private var lastTriggerTimestamp = 0L
    private var lastRejectedQr: String? = null
    private var lastRejectedTimestamp = 0L

    fun onFrameAnalyzed(analysis: QrFrameAnalysis) {
        val currentState = _uiState.value
        if (currentState.stage !is ScannerStage.Scanning) return

        _uiState.update {
            it.copy(
                isLowLight = analysis.isLowLight,
                activeQrOverlay = analysis.detectedCodes.firstOrNull(),
            )
        }

        val codes = analysis.detectedCodes
        if (codes.isEmpty()) return

        if (codes.size > 1) {
            setErrorThrottled(ScannerError.MultipleQrCodes, "__multiple__")
            return
        }

        val detected = codes.first()
        val now = System.currentTimeMillis()
        if (captureInProgress || now - lastTriggerTimestamp < 1800L) {
            return
        }

        if (detected.rawValue in sessionRegisteredPayloads) {
            setErrorThrottled(ScannerError.DuplicateInSession, detected.rawValue)
            return
        }

        when (val parsed = qrParser.parse(detected.rawValue)) {
            is QrParseResult.Invalid -> {
                setErrorThrottled(ScannerError.InvalidQr(parsed.error, parsed.detail), detected.rawValue)
            }
            is QrParseResult.Success -> {
                // Verify against Room DB before capturing high-res frame
                captureInProgress = true
                lastTriggerTimestamp = now
                viewModelScope.launch {
                    val existing = personRepository.findDuplicate(
                        parsed.data.uniqueIdentifier,
                        parsed.data.rawContent,
                    )
                    if (existing != null) {
                        captureInProgress = false
                        setErrorThrottled(ScannerError.DuplicateInDatabase(existing), detected.rawValue)
                    } else {
                        pendingQrData = parsed.data
                        pendingQrBox = detected.normalizedRect
                        _uiState.update {
                            it.copy(
                                stage = ScannerStage.Processing,
                                error = null,
                            )
                        }
                        _events.send(ScannerEvent.TriggerHighResCapture)
                    }
                }
            }
        }
    }

    fun onHighResCaptured(bitmap: Bitmap) {
        val fallbackData = pendingQrData
        val fallbackBox = pendingQrBox
        viewModelScope.launch {
            val result = documentProcessor.processCapturedDocument(
                documentBitmap = bitmap,
                layoutMode = layoutMode.value,
                fallbackRawQr = fallbackData?.rawContent,
                fallbackNormalizedQrRect = fallbackBox,
            )

            captureInProgress = false
            when (result) {
                is DocumentProcessResult.Success -> {
                    val existing = personRepository.findDuplicate(
                        result.parsedQrData.uniqueIdentifier,
                        result.parsedQrData.rawContent,
                    )
                    if (existing != null) {
                        _uiState.update {
                            it.copy(
                                stage = ScannerStage.Scanning,
                                error = ScannerError.DuplicateInDatabase(existing),
                            )
                        }
                        return@launch
                    }

                    _uiState.update {
                        it.copy(
                            stage = ScannerStage.Confirmation(
                                parsedQrData = result.parsedQrData,
                                extraction = result.extraction,
                                firstName = result.parsedQrData.firstName,
                                lastName = result.parsedQrData.lastName,
                                dateOfBirth = result.parsedQrData.dateOfBirth,
                            ),
                            error = null,
                        )
                    }
                }
                is DocumentProcessResult.MultipleQrCodes -> {
                    _uiState.update {
                        it.copy(
                            stage = ScannerStage.Scanning,
                            error = ScannerError.MultipleQrCodes,
                        )
                    }
                }
                is DocumentProcessResult.InvalidQr -> {
                    _uiState.update {
                        it.copy(
                            stage = ScannerStage.Scanning,
                            error = ScannerError.InvalidQr(result.error, result.detail),
                        )
                    }
                }
                DocumentProcessResult.QrNotFoundInCapture -> {
                    _uiState.update {
                        it.copy(
                            stage = ScannerStage.Scanning,
                            error = ScannerError.CaptureFailed,
                        )
                    }
                }
            }
        }
    }

    fun onCaptureFailed() {
        captureInProgress = false
        _uiState.update {
            it.copy(
                stage = ScannerStage.Scanning,
                error = ScannerError.CaptureFailed,
            )
        }
    }

    fun toggleTorch() {
        _uiState.update { it.copy(torchEnabled = !it.torchEnabled) }
    }

    fun dismissError() {
        _uiState.update { it.copy(error = null) }
    }

    fun updateConfirmationFields(firstName: String, lastName: String, dateOfBirth: String) {
        _uiState.update { state ->
            val stage = state.stage
            if (stage is ScannerStage.Confirmation) {
                state.copy(
                    stage = stage.copy(
                        firstName = firstName,
                        lastName = lastName,
                        dateOfBirth = dateOfBirth,
                        hasValidationError = false,
                    ),
                )
            } else {
                state
            }
        }
    }

    fun openManualCrop() {
        _uiState.update { state ->
            val stage = state.stage
            if (stage is ScannerStage.Confirmation) {
                val doc = stage.extraction.documentBitmap
                val box = stage.extraction.portraitBoundingBox
                val initialRect = NormalizedCropRect(
                    left = (box.left.toFloat() / doc.width).coerceIn(0f, 0.9f),
                    top = (box.top.toFloat() / doc.height).coerceIn(0f, 0.9f),
                    right = (box.right.toFloat() / doc.width).coerceIn(0.1f, 1f),
                    bottom = (box.bottom.toFloat() / doc.height).coerceIn(0.1f, 1f),
                )
                state.copy(
                    stage = ScannerStage.ManualCrop(
                        parsedQrData = stage.parsedQrData,
                        extraction = stage.extraction,
                        firstName = stage.firstName,
                        lastName = stage.lastName,
                        dateOfBirth = stage.dateOfBirth,
                        cropRect = initialRect,
                    ),
                )
            } else {
                state
            }
        }
    }

    fun updateManualCropRect(rect: NormalizedCropRect) {
        _uiState.update { state ->
            val stage = state.stage
            if (stage is ScannerStage.ManualCrop) {
                state.copy(stage = stage.copy(cropRect = rect))
            } else {
                state
            }
        }
    }

    fun applyManualCrop() {
        val stage = _uiState.value.stage as? ScannerStage.ManualCrop ?: return
        viewModelScope.launch {
            val doc = stage.extraction.documentBitmap
            val cropped = photographExtractionService.cropManual(doc, stage.cropRect)
            val updatedPixelBox = stage.cropRect.toPixelRect(doc.width, doc.height)
            _uiState.update {
                it.copy(
                    stage = ScannerStage.Confirmation(
                        parsedQrData = stage.parsedQrData,
                        extraction = stage.extraction.copy(
                            croppedPortrait = cropped,
                            portraitBoundingBox = updatedPixelBox,
                        ),
                        firstName = stage.firstName,
                        lastName = stage.lastName,
                        dateOfBirth = stage.dateOfBirth,
                    ),
                )
            }
        }
    }

    fun cancelManualCrop() {
        val stage = _uiState.value.stage as? ScannerStage.ManualCrop ?: return
        _uiState.update {
            it.copy(
                stage = ScannerStage.Confirmation(
                    parsedQrData = stage.parsedQrData,
                    extraction = stage.extraction,
                    firstName = stage.firstName,
                    lastName = stage.lastName,
                    dateOfBirth = stage.dateOfBirth,
                ),
            )
        }
    }

    fun confirmAndSave() {
        val stage = _uiState.value.stage as? ScannerStage.Confirmation ?: return
        if (stage.isSaving) return
        if (stage.firstName.isBlank() || stage.lastName.isBlank()) {
            _uiState.update {
                it.copy(stage = stage.copy(hasValidationError = true))
            }
            return
        }

        _uiState.update { it.copy(stage = stage.copy(isSaving = true)) }
        viewModelScope.launch {
            val result = personRepository.registerPerson(
                parsedData = stage.parsedQrData,
                firstName = stage.firstName,
                lastName = stage.lastName,
                dateOfBirth = stage.dateOfBirth,
                portraitBitmap = stage.extraction.croppedPortrait,
            )

            result.fold(
                onSuccess = {
                    sessionRegisteredPayloads.add(stage.parsedQrData.rawContent)
                    pendingQrData = null
                    pendingQrBox = null
                    _uiState.update {
                        it.copy(stage = ScannerStage.Scanning, error = null)
                    }
                    _events.send(ScannerEvent.RegistrationSaved)
                },
                onFailure = { throwable ->
                    val error = if (throwable is DuplicatePersonException) {
                        ScannerError.DuplicateInDatabase(throwable.existingPerson)
                    } else {
                        ScannerError.CaptureFailed
                    }
                    _uiState.update {
                        it.copy(stage = ScannerStage.Scanning, error = error)
                    }
                },
            )
        }
    }

    fun cancelAndRescan() {
        captureInProgress = false
        pendingQrData = null
        pendingQrBox = null
        lastTriggerTimestamp = System.currentTimeMillis()
        _uiState.update {
            it.copy(
                stage = ScannerStage.Scanning,
                error = null,
            )
        }
    }

    fun setLayoutMode(mode: DocumentLayoutMode) {
        viewModelScope.launch {
            preferencesRepository.setDocumentLayoutMode(mode)
        }
    }

    private fun setErrorThrottled(error: ScannerError, key: String) {
        val now = System.currentTimeMillis()
        if (key == lastRejectedQr && now - lastRejectedTimestamp < 2200L) {
            return
        }
        lastRejectedQr = key
        lastRejectedTimestamp = now
        _uiState.update { it.copy(error = error) }
    }

    class Factory(
        private val personRepository: PersonRepository,
        private val preferencesRepository: AppPreferencesRepository,
        private val qrParser: QRParser,
        private val documentProcessor: DocumentProcessor,
        private val photographExtractionService: PhotographExtractionService,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ScannerViewModel(
                personRepository = personRepository,
                preferencesRepository = preferencesRepository,
                qrParser = qrParser,
                documentProcessor = documentProcessor,
                photographExtractionService = photographExtractionService,
            ) as T
        }
    }
}
