package com.example.qrscanner

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import com.example.qrscanner.domain.model.DocumentLayoutMode
import com.example.qrscanner.scanner.NormalizedCropRect
import com.example.qrscanner.scanner.PhotographExtractionService
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PhotographExtractionServiceTest {

    private val service = PhotographExtractionService()

    @Test
    fun `extractPortrait locates portrait photo positioned to the right of QR code`() = runTest {
        val docBitmap = Bitmap.createBitmap(800, 500, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(docBitmap)
        canvas.drawColor(Color.WHITE)

        // Draw QR code box on the left
        val qrRect = Rect(80, 130, 280, 330)
        val qrPaint = Paint().apply { color = Color.BLACK }
        canvas.drawRect(qrRect, qrPaint)

        // Draw colorful portrait block on the right
        val photoPaint = Paint().apply { color = Color.rgb(42, 118, 168) }
        val expectedPhoto = Rect(440, 100, 660, 380)
        canvas.drawRect(expectedPhoto, photoPaint)
        // Add inner head/shoulders contrast
        val skinPaint = Paint().apply { color = Color.rgb(218, 168, 136) }
        canvas.drawCircle(550f, 195f, 45f, skinPaint)

        val result = service.extractPortrait(
            documentBitmap = docBitmap,
            qrBoundingBox = qrRect,
            layoutMode = DocumentLayoutMode.AUTO,
        )

        assertEquals(DocumentLayoutMode.PHOTO_RIGHT, result.detectedLayout)
        assertFalse(
            "Extracted portrait must not overlap QR code",
            Rect.intersects(result.portraitBoundingBox, qrRect),
        )
        assertTrue(
            "Extracted portrait should be smaller than the full document",
            result.croppedPortrait.width < docBitmap.width &&
                result.croppedPortrait.height < docBitmap.height,
        )
        assertTrue(
            "Extracted portrait should lie to the right of QR code",
            result.portraitBoundingBox.centerX() > qrRect.right,
        )
    }

    @Test
    fun `cropManual extracts exact normalized rectangle`() = runTest {
        val docBitmap = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888)
        val cropped = service.cropManual(
            documentBitmap = docBitmap,
            normalizedRect = NormalizedCropRect(0.25f, 0.25f, 0.75f, 0.75f),
        )
        assertEquals(200, cropped.width)
        assertEquals(100, cropped.height)
    }
}
