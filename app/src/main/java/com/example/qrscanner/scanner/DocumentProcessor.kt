package com.example.qrscanner.scanner

import android.graphics.Bitmap
import android.graphics.Rect
import com.example.qrscanner.domain.model.DocumentLayoutMode
import com.example.qrscanner.domain.model.ParsedQrData
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

sealed interface DocumentProcessResult {
    data class Success(
        val parsedQrData: ParsedQrData,
        val extraction: PortraitExtractionResult,
    ) : DocumentProcessResult

    data class MultipleQrCodes(val count: Int) : DocumentProcessResult
    data class InvalidQr(val error: QrValidationError, val detail: String) : DocumentProcessResult
    data object QrNotFoundInCapture : DocumentProcessResult
}

/**
 * Coordinates QR decoding + high-res QR bounding box localization + portrait extraction
 * on a captured document frame.
 */
class DocumentProcessor(
    private val qrParser: QRParser,
    private val photographExtractionService: PhotographExtractionService,
) {
    private val scannerOptions = BarcodeScannerOptions.Builder()
        .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
        .build()

    suspend fun processCapturedDocument(
        documentBitmap: Bitmap,
        layoutMode: DocumentLayoutMode,
        fallbackRawQr: String? = null,
        fallbackNormalizedQrRect: NormalizedCropRect? = null,
    ): DocumentProcessResult = withContext(Dispatchers.Default) {
        val barcodes = detectQrCodes(documentBitmap)

        if (barcodes.size > 1) {
            return@withContext DocumentProcessResult.MultipleQrCodes(barcodes.size)
        }

        val detected = barcodes.firstOrNull()
        val rawContent = detected?.rawValue ?: fallbackRawQr
        val qrBox = detected?.boundingBox
            ?: fallbackNormalizedQrRect?.toPixelRect(documentBitmap.width, documentBitmap.height)

        if (rawContent.isNullOrBlank() || qrBox == null) {
            return@withContext DocumentProcessResult.QrNotFoundInCapture
        }

        when (val parseResult = qrParser.parse(rawContent)) {
            is QrParseResult.Invalid -> {
                DocumentProcessResult.InvalidQr(parseResult.error, parseResult.detail)
            }
            is QrParseResult.Success -> {
                val extraction = photographExtractionService.extractPortrait(
                    documentBitmap = documentBitmap,
                    qrBoundingBox = qrBox,
                    layoutMode = layoutMode,
                )
                DocumentProcessResult.Success(
                    parsedQrData = parseResult.data,
                    extraction = extraction,
                )
            }
        }
    }

    private suspend fun detectQrCodes(bitmap: Bitmap): List<Barcode> {
        val scanner = BarcodeScanning.getClient(scannerOptions)
        return try {
            suspendCancellableCoroutine { continuation ->
                val image = InputImage.fromBitmap(bitmap, 0)
                scanner.process(image)
                    .addOnSuccessListener { barcodes ->
                        if (continuation.isActive) continuation.resume(barcodes)
                    }
                    .addOnFailureListener {
                        if (continuation.isActive) continuation.resume(emptyList())
                    }
            }
        } finally {
            runCatching { scanner.close() }
        }
    }
}
