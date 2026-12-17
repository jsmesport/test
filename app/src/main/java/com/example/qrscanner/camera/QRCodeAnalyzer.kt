package com.example.qrscanner.camera

import android.graphics.Rect
import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.example.qrscanner.scanner.NormalizedCropRect
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.nio.ByteBuffer

data class DetectedQrBox(
    val rawValue: String,
    val normalizedRect: NormalizedCropRect,
)

data class QrFrameAnalysis(
    val detectedCodes: List<DetectedQrBox>,
    val isLowLight: Boolean,
)

class QRCodeAnalyzer(
    private val onAnalysisResult: (QrFrameAnalysis) -> Unit,
) : ImageAnalysis.Analyzer {

    private val scanner = BarcodeScanning.getClient(
        BarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .build(),
    )

    @Volatile
    private var isClosed = false

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(imageProxy: ImageProxy) {
        if (isClosed) {
            imageProxy.close()
            return
        }

        val mediaImage = imageProxy.image
        if (mediaImage == null) {
            imageProxy.close()
            return
        }

        val rotationDegrees = imageProxy.imageInfo.rotationDegrees
        val isSwapped = rotationDegrees == 90 || rotationDegrees == 270
        val uprightWidth = if (isSwapped) imageProxy.height else imageProxy.width
        val uprightHeight = if (isSwapped) imageProxy.width else imageProxy.height

        val avgLuma = estimateAverageLuminance(imageProxy.planes[0].buffer)
        val isLowLight = avgLuma < 40.0

        val inputImage = InputImage.fromMediaImage(mediaImage, rotationDegrees)
        scanner.process(inputImage)
            .addOnSuccessListener { barcodes ->
                if (!isClosed) {
                    val detected = barcodes.mapNotNull { barcode ->
                        val raw = barcode.rawValue?.trim()
                        val box = barcode.boundingBox
                        if (raw.isNullOrEmpty() || box == null || uprightWidth <= 0 || uprightHeight <= 0) {
                            null
                        } else {
                            DetectedQrBox(
                                rawValue = raw,
                                normalizedRect = normalizeRect(box, uprightWidth, uprightHeight),
                            )
                        }
                    }
                    onAnalysisResult(
                        QrFrameAnalysis(
                            detectedCodes = detected,
                            isLowLight = isLowLight,
                        ),
                    )
                }
            }
            .addOnFailureListener {
                if (!isClosed) {
                    onAnalysisResult(QrFrameAnalysis(emptyList(), isLowLight))
                }
            }
            .addOnCompleteListener {
                imageProxy.close()
            }
    }

    fun close() {
        isClosed = true
        runCatching { scanner.close() }
    }

    private fun normalizeRect(rect: Rect, width: Int, height: Int): NormalizedCropRect {
        return NormalizedCropRect(
            left = (rect.left.toFloat() / width).coerceIn(0f, 1f),
            top = (rect.top.toFloat() / height).coerceIn(0f, 1f),
            right = (rect.right.toFloat() / width).coerceIn(0f, 1f),
            bottom = (rect.bottom.toFloat() / height).coerceIn(0f, 1f),
        )
    }

    private fun estimateAverageLuminance(buffer: ByteBuffer): Double {
        val dup = buffer.duplicate()
        dup.rewind()
        val total = dup.remaining()
        if (total == 0) return 128.0
        val step = (total / 256).coerceAtLeast(1)
        var sum = 0L
        var count = 0
        var i = 0
        while (i < total) {
            sum += (dup.get(i).toInt() and 0xFF)
            count++
            i += step
        }
        return if (count == 0) 128.0 else sum.toDouble() / count
    }
}
