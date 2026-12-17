package com.example.qrscanner.ui.scanner

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.qrscanner.camera.CameraManager
import com.example.qrscanner.camera.DetectedQrBox
import com.example.qrscanner.domain.model.DocumentLayoutMode
import com.example.qrscanner.scanner.QrValidationError
import com.example.qrscanner.ui.confirmation.RegistrationConfirmationDialog
import com.example.qrscanner.viewmodel.ScannerError
import com.example.qrscanner.viewmodel.ScannerEvent
import com.example.qrscanner.viewmodel.ScannerStage
import com.example.qrscanner.viewmodel.ScannerViewModel
import com.example.ui.theme.StatusWarning

@Composable
fun ScannerScreen(
    viewModel: ScannerViewModel,
    onNavigateBack: () -> Unit,
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val layoutMode by viewModel.layoutMode.collectAsStateWithLifecycle()

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var permissionRequested by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPermission = granted
        permissionRequested = true
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val savedToastText = stringResource(R.string.confirm_saved_toast)
    val cameraManager = remember { CameraManager(context.applicationContext) }

    DisposableEffect(Unit) {
        onDispose {
            cameraManager.release()
        }
    }

    LaunchedEffect(uiState.torchEnabled, hasCameraPermission) {
        if (hasCameraPermission) {
            cameraManager.setTorchEnabled(uiState.torchEnabled)
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                ScannerEvent.TriggerHighResCapture -> {
                    cameraManager.captureHighResFrame(
                        onCaptured = { bitmap -> viewModel.onHighResCaptured(bitmap) },
                        onError = { viewModel.onCaptureFailed() },
                    )
                }
                ScannerEvent.RegistrationSaved -> {
                    Toast.makeText(context, savedToastText, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    if (!hasCameraPermission) {
        CameraPermissionScreen(
            permissionDenied = permissionRequested,
            onRequestPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) },
            onOpenSettings = {
                val intent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", context.packageName, null),
                )
                context.startActivity(intent)
            },
            onBack = onNavigateBack,
        )
        return
    }

    // Manual crop overlay takes full screen when active
    val currentStage = uiState.stage
    if (currentStage is ScannerStage.ManualCrop) {
        ManualCropScreen(
            documentBitmap = currentStage.extraction.documentBitmap,
            initialCropRect = currentStage.cropRect,
            onCropRectChanged = viewModel::updateManualCropRect,
            onApply = viewModel::applyManualCrop,
            onCancel = viewModel::cancelManualCrop,
        )
        return
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        CameraLivePreview(
            cameraManager = cameraManager,
            onAnalysisResult = viewModel::onFrameAnalyzed,
            onCameraError = { viewModel.onCaptureFailed() },
        )

        ScannerViewfinderOverlay(
            activeQrOverlay = uiState.activeQrOverlay,
            isProcessing = currentStage is ScannerStage.Processing,
        )

        // Top Floating Controls Bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.55f),
                ) {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("scanner_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.nav_back),
                            tint = Color.White,
                        )
                    }
                }

                LayoutSelectorChip(
                    currentLayout = layoutMode,
                    onSelectLayout = viewModel::setLayoutMode,
                )

                Surface(
                    shape = CircleShape,
                    color = if (uiState.torchEnabled) {
                        MaterialTheme.colorScheme.secondary
                    } else {
                        Color.Black.copy(alpha = 0.55f)
                    },
                ) {
                    IconButton(
                        onClick = viewModel::toggleTorch,
                        modifier = Modifier.testTag("scanner_torch_button"),
                    ) {
                        Icon(
                            imageVector = if (uiState.torchEnabled) {
                                Icons.Default.FlashOn
                            } else {
                                Icons.Default.FlashOff
                            },
                            contentDescription = stringResource(
                                if (uiState.torchEnabled) R.string.scanner_torch_off else R.string.scanner_torch_on,
                            ),
                            tint = Color.White,
                        )
                    }
                }
            }

            // Low-light hint pill
            AnimatedVisibility(
                visible = uiState.isLowLight && !uiState.torchEnabled && uiState.error == null,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = StatusWarning.copy(alpha = 0.9f),
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                ) {
                    Text(
                        text = stringResource(R.string.scanner_error_low_light),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }

        // Bottom Status & Error Banner
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 20.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            uiState.error?.let { error ->
                ScannerErrorBanner(
                    error = error,
                    onDismiss = viewModel::dismissError,
                )
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.Black.copy(alpha = 0.72f),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (currentStage is ScannerStage.Processing) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = Color(0xFF4FD1C5),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Text(
                        text = stringResource(
                            if (currentStage is ScannerStage.Processing) {
                                R.string.scanner_processing
                            } else {
                                R.string.scanner_instruction
                            },
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }

        // Registration Confirmation Dialog
        if (currentStage is ScannerStage.Confirmation) {
            RegistrationConfirmationDialog(
                state = currentStage,
                onFieldsChange = viewModel::updateConfirmationFields,
                onManualCrop = viewModel::openManualCrop,
                onConfirmSave = viewModel::confirmAndSave,
                onCancelRescan = viewModel::cancelAndRescan,
            )
        }
    }
}

@Composable
private fun CameraLivePreview(
    cameraManager: CameraManager,
    onAnalysisResult: (com.example.qrscanner.camera.QrFrameAnalysis) -> Unit,
    onCameraError: (Throwable) -> Unit,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    AndroidView(
        factory = { ctx ->
            PreviewView(ctx).apply {
                scaleType = PreviewView.ScaleType.FILL_CENTER
                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                cameraManager.bindCamera(
                    lifecycleOwner = lifecycleOwner,
                    previewView = this,
                    onAnalysisResult = onAnalysisResult,
                    onError = onCameraError,
                )
            }
        },
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
private fun ScannerViewfinderOverlay(
    activeQrOverlay: DetectedQrBox?,
    isProcessing: Boolean,
) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val frameWidth = size.width * 0.84f
        val frameHeight = (frameWidth * 0.64f).coerceAtMost(size.height * 0.5f)
        val left = (size.width - frameWidth) / 2f
        val top = (size.height - frameHeight) / 2f
        val right = left + frameWidth
        val bottom = top + frameHeight

        val full = Path().apply {
            addRect(androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height))
        }
        val window = Path().apply {
            addRoundRect(
                androidx.compose.ui.geometry.RoundRect(
                    left = left,
                    top = top,
                    right = right,
                    bottom = bottom,
                    cornerRadius = CornerRadius(24.dp.toPx(), 24.dp.toPx()),
                ),
            )
        }
        drawPath(
            path = Path.combine(PathOperation.Difference, full, window),
            color = Color.Black.copy(alpha = 0.45f),
        )

        val borderColor = if (isProcessing) Color(0xFF4FD1C5) else Color.White.copy(alpha = 0.88f)
        drawRoundRect(
            color = borderColor,
            topLeft = Offset(left, top),
            size = Size(frameWidth, frameHeight),
            cornerRadius = CornerRadius(24.dp.toPx(), 24.dp.toPx()),
            style = Stroke(width = 2.5.dp.toPx()),
        )

        // Draw detected QR box if present
        if (activeQrOverlay != null) {
            val qr = activeQrOverlay.normalizedRect
            val qrL = qr.left * size.width
            val qrT = qr.top * size.height
            val qrW = (qr.right - qr.left) * size.width
            val qrH = (qr.bottom - qr.top) * size.height
            drawRect(
                color = Color(0xFF4FD1C5),
                topLeft = Offset(qrL, qrT),
                size = Size(qrW, qrH),
                style = Stroke(width = 3.dp.toPx()),
            )
        }
    }
}

@Composable
private fun LayoutSelectorChip(
    currentLayout: DocumentLayoutMode,
    onSelectLayout: (DocumentLayoutMode) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }

    Box {
        Surface(
            shape = CircleShape,
            color = Color.Black.copy(alpha = 0.62f),
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .clip(CircleShape)
                .clickable { expanded = true }
                .testTag("scanner_layout_chip"),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.ViewAgenda,
                    contentDescription = null,
                    tint = Color(0xFF4FD1C5),
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = stringResource(
                        R.string.scanner_layout_chip,
                        layoutModeLabel(currentLayout),
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                )
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            DocumentLayoutMode.entries.forEach { mode ->
                DropdownMenuItem(
                    text = { Text(layoutModeLabel(mode)) },
                    onClick = {
                        onSelectLayout(mode)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
fun layoutModeLabel(mode: DocumentLayoutMode): String = when (mode) {
    DocumentLayoutMode.AUTO -> stringResource(R.string.layout_auto)
    DocumentLayoutMode.PHOTO_RIGHT -> stringResource(R.string.layout_photo_right)
    DocumentLayoutMode.PHOTO_LEFT -> stringResource(R.string.layout_photo_left)
    DocumentLayoutMode.PHOTO_ABOVE -> stringResource(R.string.layout_photo_above)
    DocumentLayoutMode.PHOTO_BELOW -> stringResource(R.string.layout_photo_below)
}

@Composable
private fun ScannerErrorBanner(
    error: ScannerError,
    onDismiss: () -> Unit,
) {
    val message = when (error) {
        is ScannerError.InvalidQr -> {
            val detail = when (error.error) {
                QrValidationError.EMPTY -> "Vide"
                QrValidationError.MISSING_NAME -> "Prénom/Nom manquant"
                QrValidationError.UNRECOGNIZED_FORMAT -> error.detail.ifBlank { "Format non reconnu" }
                QrValidationError.CORRUPTED_DATA -> "Données illisibles"
            }
            stringResource(R.string.scanner_error_invalid_qr, detail)
        }
        ScannerError.DuplicateInSession -> stringResource(R.string.scanner_error_duplicate_session)
        is ScannerError.DuplicateInDatabase -> stringResource(
            R.string.scanner_error_duplicate_db,
            error.existingPerson.firstName,
            error.existingPerson.lastName,
        )
        ScannerError.MultipleQrCodes -> stringResource(R.string.scanner_error_multiple_qr)
        ScannerError.CaptureFailed -> stringResource(R.string.scanner_error_capture_failed)
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Default.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.action_close),
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun CameraPermissionScreen(
    permissionDenied: Boolean,
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit,
    onBack: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.CameraAlt,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(34.dp),
                )
            }
            Text(
                text = stringResource(R.string.scanner_permission_title),
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
            )
            Text(
                text = stringResource(
                    if (permissionDenied) R.string.scanner_permission_denied else R.string.scanner_permission_desc,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Button(
                onClick = if (permissionDenied) onOpenSettings else onRequestPermission,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
            ) {
                Text(
                    text = stringResource(
                        if (permissionDenied) R.string.scanner_open_settings else R.string.scanner_permission_grant,
                    ),
                )
            }
            OutlinedButton(
                onClick = onBack,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Text(stringResource(R.string.nav_back))
            }
        }
    }
}
