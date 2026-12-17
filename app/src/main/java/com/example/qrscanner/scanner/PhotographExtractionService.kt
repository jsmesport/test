package com.example.qrscanner.scanner

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import com.example.qrscanner.domain.model.DocumentLayoutMode
import com.example.qrscanner.domain.model.ExtractionConfidence
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class NormalizedCropRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    fun toPixelRect(width: Int, height: Int): Rect {
        val l = (left.coerceIn(0f, 0.95f) * width).roundToInt()
        val t = (top.coerceIn(0f, 0.95f) * height).roundToInt()
        val r = (right.coerceIn((l.toFloat() / width) + 0.05f, 1f) * width).roundToInt()
        val b = (bottom.coerceIn((t.toFloat() / height) + 0.05f, 1f) * height).roundToInt()
        return Rect(
            l.coerceIn(0, width - 2),
            t.coerceIn(0, height - 2),
            r.coerceIn(l + 2, width),
            b.coerceIn(t + 2, height),
        )
    }
}

data class PortraitExtractionResult(
    val documentBitmap: Bitmap,
    val croppedPortrait: Bitmap,
    val qrBoundingBox: Rect,
    val portraitBoundingBox: Rect,
    val confidence: ExtractionConfidence,
    val detectedLayout: DocumentLayoutMode,
)

data class DocumentLayoutConfig(
    val minPortraitSizePx: Int = 40,
    val portraitAspectRatio: Float = 0.78f, // width / height (~3:4 ID photo)
    val maxOutputDimensionPx: Int = 960,
)

/**
 * Extracts the person's portrait photograph located next to a QR code on the same physical document.
 * Pipeline:
 * 1. Uses ML Kit Face Detection to locate the face adjacent to the QR code bounding box.
 * 2. Expands the face bounding box into an ID portrait frame without overlapping the QR code.
 * 3. If no face is detected (e.g., low contrast, small print, stylized portrait), evaluates
 *    candidate regions relative to the QR code using color variance, saturation, and edge energy,
 *    guided by configurable DocumentLayoutMode.
 * 4. Reports ExtractionConfidence so the UI can highlight or offer instant manual recropping.
 */
class PhotographExtractionService(
    private val config: DocumentLayoutConfig = DocumentLayoutConfig(),
    private val faceDetectorProvider: (() -> FaceDetector)? = null,
) {

    suspend fun extractPortrait(
        documentBitmap: Bitmap,
        qrBoundingBox: Rect,
        layoutMode: DocumentLayoutMode = DocumentLayoutMode.AUTO,
    ): PortraitExtractionResult = withContext(Dispatchers.Default) {
        val safeQrRect = clampRect(qrBoundingBox, documentBitmap.width, documentBitmap.height)
        val detectedFaces = runCatching { detectFaces(documentBitmap) }.getOrDefault(emptyList())

        val validFaces = detectedFaces.filter { face ->
            val cx = face.boundingBox.centerX()
            val cy = face.boundingBox.centerY()
            !safeQrRect.contains(cx, cy)
        }

        val bestFace = selectBestFace(validFaces, safeQrRect, layoutMode)
        if (bestFace != null) {
            val (portraitRect, detectedSide) = buildPortraitRectFromFace(
                faceBox = bestFace.boundingBox,
                qrBox = safeQrRect,
                docWidth = documentBitmap.width,
                docHeight = documentBitmap.height,
            )
            val cropped = safeCropAndScale(documentBitmap, portraitRect)
            return@withContext PortraitExtractionResult(
                documentBitmap = documentBitmap,
                croppedPortrait = cropped,
                qrBoundingBox = safeQrRect,
                portraitBoundingBox = portraitRect,
                confidence = ExtractionConfidence.HIGH,
                detectedLayout = detectedSide,
            )
        }

        // Fallback: geometric + visual richness region analysis relative to QR code
        val heuristic = detectPortraitRegionByVisualAnalysis(
            bitmap = documentBitmap,
            qrBox = safeQrRect,
            layoutMode = layoutMode,
        )
        val cropped = safeCropAndScale(documentBitmap, heuristic.rect)
        PortraitExtractionResult(
            documentBitmap = documentBitmap,
            croppedPortrait = cropped,
            qrBoundingBox = safeQrRect,
            portraitBoundingBox = heuristic.rect,
            confidence = heuristic.confidence,
            detectedLayout = heuristic.side,
        )
    }

    suspend fun cropManual(
        documentBitmap: Bitmap,
        normalizedRect: NormalizedCropRect,
    ): Bitmap = withContext(Dispatchers.Default) {
        val pixelRect = normalizedRect.toPixelRect(documentBitmap.width, documentBitmap.height)
        safeCropAndScale(documentBitmap, pixelRect)
    }

    private suspend fun detectFaces(bitmap: Bitmap): List<Face> {
        val detector = faceDetectorProvider?.invoke() ?: FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
                .setMinFaceSize(0.05f)
                .build(),
        )
        val shouldClose = faceDetectorProvider == null
        return try {
            suspendCancellableCoroutine { continuation ->
                val inputImage = InputImage.fromBitmap(bitmap, 0)
                detector.process(inputImage)
                    .addOnSuccessListener { faces ->
                        if (continuation.isActive) continuation.resume(faces)
                    }
                    .addOnFailureListener {
                        if (continuation.isActive) continuation.resume(emptyList())
                    }
            }
        } finally {
            if (shouldClose) {
                runCatching { detector.close() }
            }
        }
    }

    private fun selectBestFace(
        faces: List<Face>,
        qrBox: Rect,
        layoutMode: DocumentLayoutMode,
    ): Face? {
        if (faces.isEmpty()) return null
        val filtered = when (layoutMode) {
            DocumentLayoutMode.PHOTO_RIGHT -> faces.filter { it.boundingBox.centerX() > qrBox.centerX() }
            DocumentLayoutMode.PHOTO_LEFT -> faces.filter { it.boundingBox.centerX() < qrBox.centerX() }
            DocumentLayoutMode.PHOTO_ABOVE -> faces.filter { it.boundingBox.centerY() < qrBox.centerY() }
            DocumentLayoutMode.PHOTO_BELOW -> faces.filter { it.boundingBox.centerY() > qrBox.centerY() }
            DocumentLayoutMode.AUTO -> faces
        }.ifEmpty { faces }

        return filtered.maxByOrNull { face ->
            val area = face.boundingBox.width() * face.boundingBox.height()
            val dist = hypot(
                (face.boundingBox.centerX() - qrBox.centerX()).toDouble(),
                (face.boundingBox.centerY() - qrBox.centerY()).toDouble(),
            )
            area.toDouble() - dist * 0.5
        }
    }

    private fun buildPortraitRectFromFace(
        faceBox: Rect,
        qrBox: Rect,
        docWidth: Int,
        docHeight: Int,
    ): Pair<Rect, DocumentLayoutMode> {
        val targetWidth = (faceBox.width() * 1.95f).roundToInt().coerceAtLeast(config.minPortraitSizePx)
        val targetHeight = (targetWidth / config.portraitAspectRatio).roundToInt()
            .coerceAtLeast((faceBox.height() * 2.15f).roundToInt())

        val centerX = faceBox.centerX()
        var left = centerX - targetWidth / 2
        var right = left + targetWidth
        var top = faceBox.top - (faceBox.height() * 0.42f).roundToInt()
        var bottom = top + targetHeight

        // Clamp within document bounds
        if (left < 0) {
            right = min(docWidth, right - left)
            left = 0
        }
        if (right > docWidth) {
            left = max(0, left - (right - docWidth))
            right = docWidth
        }
        if (top < 0) {
            bottom = min(docHeight, bottom - top)
            top = 0
        }
        if (bottom > docHeight) {
            top = max(0, top - (bottom - docHeight))
            bottom = docHeight
        }

        // Prevent overlap with the QR code box
        val rect = Rect(left, top, right, bottom)
        val dx = faceBox.centerX() - qrBox.centerX()
        val dy = faceBox.centerY() - qrBox.centerY()
        val side = determineRelativeSide(dx, dy)

        if (Rect.intersects(rect, qrBox)) {
            val margin = max(4, (qrBox.width() * 0.04f).roundToInt())
            when (side) {
                DocumentLayoutMode.PHOTO_RIGHT -> rect.left = max(rect.left, qrBox.right + margin)
                DocumentLayoutMode.PHOTO_LEFT -> rect.right = min(rect.right, qrBox.left - margin)
                DocumentLayoutMode.PHOTO_BELOW -> rect.top = max(rect.top, qrBox.bottom + margin)
                DocumentLayoutMode.PHOTO_ABOVE -> rect.bottom = min(rect.bottom, qrBox.top - margin)
                DocumentLayoutMode.AUTO -> Unit
            }
        }

        if (rect.width() < config.minPortraitSizePx || rect.height() < config.minPortraitSizePx) {
            return clampRect(faceBox, docWidth, docHeight) to side
        }
        return clampRect(rect, docWidth, docHeight) to side
    }

    internal data class HeuristicCandidate(
        val rect: Rect,
        val side: DocumentLayoutMode,
        val score: Double,
        val confidence: ExtractionConfidence,
    )

    internal fun detectPortraitRegionByVisualAnalysis(
        bitmap: Bitmap,
        qrBox: Rect,
        layoutMode: DocumentLayoutMode,
    ): HeuristicCandidate {
        val docW = bitmap.width
        val docH = bitmap.height
        val qrSize = max(qrBox.width(), qrBox.height()).coerceAtLeast(40)
        val gap = (qrSize * 0.14f).roundToInt()
        val expectedW = (qrSize * 1.15f).roundToInt()
        val expectedH = (expectedW / config.portraitAspectRatio).roundToInt()

        val candidatesOrder = when (layoutMode) {
            DocumentLayoutMode.AUTO -> listOf(
                DocumentLayoutMode.PHOTO_RIGHT,
                DocumentLayoutMode.PHOTO_LEFT,
                DocumentLayoutMode.PHOTO_ABOVE,
                DocumentLayoutMode.PHOTO_BELOW,
            )
            else -> listOf(layoutMode)
        }

        val scored = candidatesOrder.mapNotNull { side ->
            val rawCandidate = when (side) {
                DocumentLayoutMode.PHOTO_RIGHT -> Rect(
                    qrBox.right + gap,
                    qrBox.centerY() - expectedH / 2,
                    qrBox.right + gap + expectedW,
                    qrBox.centerY() + expectedH / 2,
                )
                DocumentLayoutMode.PHOTO_LEFT -> Rect(
                    qrBox.left - gap - expectedW,
                    qrBox.centerY() - expectedH / 2,
                    qrBox.left - gap,
                    qrBox.centerY() + expectedH / 2,
                )
                DocumentLayoutMode.PHOTO_ABOVE -> Rect(
                    qrBox.centerX() - expectedW / 2,
                    qrBox.top - gap - expectedH,
                    qrBox.centerX() + expectedW / 2,
                    qrBox.top - gap,
                )
                DocumentLayoutMode.PHOTO_BELOW -> Rect(
                    qrBox.centerX() - expectedW / 2,
                    qrBox.bottom + gap,
                    qrBox.centerX() + expectedW / 2,
                    qrBox.bottom + gap + expectedH,
                )
                DocumentLayoutMode.AUTO -> return@mapNotNull null
            }

            val clamped = clampRect(rawCandidate, docW, docH)
            if (clamped.width() < config.minPortraitSizePx || clamped.height() < config.minPortraitSizePx) {
                return@mapNotNull null
            }
            if (Rect.intersects(clamped, qrBox)) {
                return@mapNotNull null
            }

            val refined = refineBorders(bitmap, clamped)
            val score = scorePhotoRegion(bitmap, refined)
            val confidence = when {
                score >= 38.0 -> ExtractionConfidence.MEDIUM
                else -> ExtractionConfidence.LOW
            }
            HeuristicCandidate(refined, side, score, confidence)
        }

        val winner = scored.maxByOrNull { it.score }
        if (winner != null) return winner

        // Ultimate fallback: largest non-QR side of the document
        val fallbackSide = if (docW - qrBox.right >= qrBox.left) {
            DocumentLayoutMode.PHOTO_RIGHT
        } else {
            DocumentLayoutMode.PHOTO_LEFT
        }
        val fallbackRect = if (fallbackSide == DocumentLayoutMode.PHOTO_RIGHT) {
            Rect((qrBox.right + 8).coerceAtMost(docW - 20), 0, docW, docH)
        } else {
            Rect(0, 0, (qrBox.left - 8).coerceAtLeast(20), docH)
        }
        return HeuristicCandidate(
            rect = clampRect(fallbackRect, docW, docH),
            side = fallbackSide,
            score = 0.0,
            confidence = ExtractionConfidence.LOW,
        )
    }

    /**
     * Scores how likely a region contains a printed portrait photo vs blank paper or plain text.
     * Combines luminance standard deviation, saturation richness, and gradient smoothness.
     */
    private fun scorePhotoRegion(bitmap: Bitmap, rect: Rect): Double {
        val stepX = max(1, rect.width() / 24)
        val stepY = max(1, rect.height() / 24)

        var count = 0
        var sumLum = 0.0
        var sumLumSq = 0.0
        var sumSat = 0.0
        var nonWhiteCount = 0

        var y = rect.top
        while (y < rect.bottom) {
            var x = rect.left
            while (x < rect.right) {
                val pixel = bitmap.getPixel(x, y)
                val r = Color.red(pixel)
                val g = Color.green(pixel)
                val b = Color.blue(pixel)
                val lum = 0.299 * r + 0.587 * g + 0.114 * b
                val maxC = max(r, max(g, b))
                val minC = min(r, min(g, b))
                val sat = if (maxC == 0) 0.0 else (maxC - minC).toDouble() / maxC.toDouble()

                sumLum += lum
                sumLumSq += lum * lum
                sumSat += sat
                if (lum < 232.0) nonWhiteCount++
                count++
                x += stepX
            }
            y += stepY
        }

        if (count == 0) return 0.0
        val meanLum = sumLum / count
        val variance = max(0.0, (sumLumSq / count) - (meanLum * meanLum))
        val stdDev = sqrt(variance)
        val meanSat = (sumSat / count) * 100.0
        val fillRatio = (nonWhiteCount.toDouble() / count) * 100.0

        return stdDev * 0.8 + meanSat * 0.6 + fillRatio * 0.35
    }

    /**
     * Trims uniform bright paper margins around a candidate portrait region.
     */
    private fun refineBorders(bitmap: Bitmap, rect: Rect): Rect {
        val w = rect.width()
        val h = rect.height()
        if (w < 60 || h < 60) return rect

        fun rowIsBlank(y: Int): Boolean {
            val step = max(1, w / 16)
            var dark = 0
            var total = 0
            var x = rect.left
            while (x < rect.right) {
                val p = bitmap.getPixel(x, y)
                val lum = 0.299 * Color.red(p) + 0.587 * Color.green(p) + 0.114 * Color.blue(p)
                if (lum < 225.0) dark++
                total++
                x += step
            }
            return total > 0 && (dark.toFloat() / total) < 0.15f
        }

        fun colIsBlank(x: Int): Boolean {
            val step = max(1, h / 16)
            var dark = 0
            var total = 0
            var y = rect.top
            while (y < rect.bottom) {
                val p = bitmap.getPixel(x, y)
                val lum = 0.299 * Color.red(p) + 0.587 * Color.green(p) + 0.114 * Color.blue(p)
                if (lum < 225.0) dark++
                total++
                y += step
            }
            return total > 0 && (dark.toFloat() / total) < 0.15f
        }

        var top = rect.top
        var bottom = rect.bottom
        var left = rect.left
        var right = rect.right

        val maxTrimY = (h * 0.2f).roundToInt()
        val maxTrimX = (w * 0.2f).roundToInt()

        var trimmed = 0
        while (trimmed < maxTrimY && top < bottom - config.minPortraitSizePx && rowIsBlank(top)) {
            top += 2
            trimmed += 2
        }
        trimmed = 0
        while (trimmed < maxTrimY && bottom - 1 > top + config.minPortraitSizePx && rowIsBlank(bottom - 1)) {
            bottom -= 2
            trimmed += 2
        }
        trimmed = 0
        while (trimmed < maxTrimX && left < right - config.minPortraitSizePx && colIsBlank(left)) {
            left += 2
            trimmed += 2
        }
        trimmed = 0
        while (trimmed < maxTrimX && right - 1 > left + config.minPortraitSizePx && colIsBlank(right - 1)) {
            right -= 2
            trimmed += 2
        }

        return Rect(left, top, right, bottom)
    }

    private fun determineRelativeSide(dx: Int, dy: Int): DocumentLayoutMode {
        return if (abs(dx) >= abs(dy)) {
            if (dx >= 0) DocumentLayoutMode.PHOTO_RIGHT else DocumentLayoutMode.PHOTO_LEFT
        } else {
            if (dy >= 0) DocumentLayoutMode.PHOTO_BELOW else DocumentLayoutMode.PHOTO_ABOVE
        }
    }

    private fun safeCropAndScale(source: Bitmap, rect: Rect): Bitmap {
        val safe = clampRect(rect, source.width, source.height)
        val cropped = Bitmap.createBitmap(source, safe.left, safe.top, safe.width(), safe.height())
        val maxDim = max(cropped.width, cropped.height)
        if (maxDim <= config.maxOutputDimensionPx) return cropped
        val scale = config.maxOutputDimensionPx.toFloat() / maxDim.toFloat()
        val outW = (cropped.width * scale).roundToInt().coerceAtLeast(1)
        val outH = (cropped.height * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(cropped, outW, outH, true)
    }

    private fun clampRect(rect: Rect, width: Int, height: Int): Rect {
        val l = rect.left.coerceIn(0, max(0, width - 2))
        val t = rect.top.coerceIn(0, max(0, height - 2))
        val r = rect.right.coerceIn(l + 2, width)
        val b = rect.bottom.coerceIn(t + 2, height)
        return Rect(l, t, r, b)
    }

    private fun hypot(dx: Double, dy: Double): Double = sqrt(dx * dx + dy * dy)
}
