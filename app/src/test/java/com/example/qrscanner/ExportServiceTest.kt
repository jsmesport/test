package com.example.qrscanner

import com.example.qrscanner.data.storage.PhotoStorageManager
import com.example.qrscanner.domain.model.Person
import com.example.qrscanner.utils.ExportService
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipInputStream

class ExportServiceTest {

    @Test
    fun `buildCsvContent formats Excel semicolon CSV with escaping`() {
        val dummyStorage = PhotoStorageManager(
            android.content.ContextWrapper(null),
        )
        val service = ExportService(dummyStorage)
        val person = Person(
            id = 42L,
            qrCodeContent = """{"nom":"El-Mansouri;Jr"}""",
            firstName = "Sami",
            lastName = "El-Mansouri",
            dateOfBirth = "1991-04-12",
            photoPath = "",
            registrationDate = 1700000000000L,
            uniqueIdentifier = "UID-42",
        )

        val csv = service.buildCsvContent(listOf(person)) { "photos/42.jpg" }
        assertTrue(csv.startsWith("ID;Prenom;Nom;Date_de_naissance;"))
        assertTrue(csv.contains("42;Sami;El-Mansouri;1991-04-12;UID-42;"))
        assertTrue(csv.contains("photos/42.jpg"))
        assertTrue(csv.contains("\"{"))
    }

    @Test
    fun `exportZip writes registrations csv and existing photo file`() = runTest {
        val tempDir = Files.createTempDirectory("qr_export_test").toFile()
        try {
            val photoFile = File(tempDir, "portrait_1.jpg").apply {
                writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte()))
            }
            val person = Person(
                id = 1L,
                qrCodeContent = "Sami|Benali|1990-01-01",
                firstName = "Sami",
                lastName = "Benali",
                dateOfBirth = "1990-01-01",
                photoPath = photoFile.absolutePath,
                registrationDate = 1700000000000L,
                uniqueIdentifier = "ID-1",
            )
            val service = ExportService(PhotoStorageManager(android.content.ContextWrapper(null)))
            val zipBytes = ByteArrayOutputStream()
            val result = service.exportZip(listOf(person), zipBytes)
            assertTrue(result.isSuccess)

            val entries = mutableListOf<String>()
            ZipInputStream(ByteArrayInputStream(zipBytes.toByteArray())).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    entries.add(entry.name)
                    entry = zis.nextEntry
                }
            }
            assertTrue(entries.contains("registrations.csv"))
            assertTrue(entries.contains("photos/1_Benali_Sami.jpg"))
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
