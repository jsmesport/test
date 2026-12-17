package com.example.qrscanner.data.storage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

class PhotoStorageManager(private val context: Context) {

    private val photosDir: File
        get() = File(context.filesDir, "photos").apply {
            if (!exists()) mkdirs()
        }

    suspend fun savePortraitBitmap(bitmap: Bitmap): String = withContext(Dispatchers.IO) {
        val filename = "portrait_${UUID.randomUUID()}.jpg"
        val outFile = File(photosDir, filename)
        FileOutputStream(outFile).use { stream ->
            val saved = bitmap.compress(Bitmap.CompressFormat.JPEG, 92, stream)
            if (!saved) {
                throw IllegalStateException("Failed to compress portrait JPEG")
            }
            stream.flush()
        }
        outFile.absolutePath
    }

    suspend fun loadBitmap(photoPath: String): Bitmap? = withContext(Dispatchers.IO) {
        if (photoPath.isBlank()) return@withContext null
        val file = File(photoPath)
        if (!file.exists()) return@withContext null
        BitmapFactory.decodeFile(file.absolutePath)
    }

    suspend fun deletePhoto(photoPath: String): Boolean = withContext(Dispatchers.IO) {
        if (photoPath.isBlank()) return@withContext false
        val file = File(photoPath)
        if (file.exists()) file.delete() else false
    }

    fun getPhotoFile(photoPath: String): File? {
        if (photoPath.isBlank()) return null
        val file = File(photoPath)
        return if (file.exists()) file else null
    }
}
