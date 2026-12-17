package com.example.qrscanner

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.qrscanner.data.database.AppDatabase
import com.example.qrscanner.data.repository.DuplicatePersonException
import com.example.qrscanner.data.repository.PersonRepository
import com.example.qrscanner.data.storage.PhotoStorageManager
import com.example.qrscanner.domain.model.ParsedQrData
import com.example.qrscanner.utils.ExportService
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PersonRepositoryAndExportTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var storage: PhotoStorageManager
    private lateinit var repository: PersonRepository
    private lateinit var exportService: ExportService

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        storage = PhotoStorageManager(context)
        repository = PersonRepository(db.personDao(), storage)
        exportService = ExportService(storage)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `register prevents duplicate and exports csv and zip with photo`() = runTest {
        val portrait = Bitmap.createBitmap(120, 160, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.CYAN)
        }
        val parsed = ParsedQrData(
            firstName = "Amira",
            lastName = "Mansouri",
            dateOfBirth = "1995-08-19",
            uniqueIdentifier = "ID-001",
            rawContent = """{"id":"ID-001","prenom":"Amira","nom":"Mansouri","dob":"1995-08-19"}""",
            formatName = "JSON",
        )

        val saved = repository.registerPerson(
            parsedData = parsed,
            firstName = "Amira",
            lastName = "Mansouri",
            dateOfBirth = "1995-08-19",
            portraitBitmap = portrait,
        )
        assertTrue(saved.isSuccess)
        val person = saved.getOrThrow()
        assertTrue(File(person.photoPath).exists())

        // Duplicate attempt must fail cleanly
        val duplicate = repository.registerPerson(
            parsedData = parsed,
            firstName = "Amira",
            lastName = "Mansouri",
            dateOfBirth = "1995-08-19",
            portraitBitmap = portrait,
        )
        assertTrue(duplicate.isFailure)
        assertTrue(duplicate.exceptionOrNull() is DuplicatePersonException)

        val all = repository.allPeople.first()
        assertEquals(1, all.size)

        // Verify CSV export
        val csvStream = ByteArrayOutputStream()
        val csvRes = exportService.exportCsv(all, csvStream)
        assertTrue(csvRes.isSuccess)
        val csvText = csvStream.toString("UTF-8")
        assertTrue(csvText.contains("Amira"))
        assertTrue(csvText.contains("Mansouri"))
        assertTrue(csvText.contains("ID-001"))

        // Verify ZIP export includes CSV and portrait JPEG
        val zipStream = ByteArrayOutputStream()
        val zipRes = exportService.exportZip(all, zipStream)
        assertTrue(zipRes.isSuccess)

        val entries = mutableListOf<String>()
        ZipInputStream(ByteArrayInputStream(zipStream.toByteArray())).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                entries.add(entry.name)
                entry = zis.nextEntry
            }
        }
        assertTrue(entries.contains("registrations.csv"))
        assertTrue(entries.any { it.startsWith("photos/") && it.endsWith(".jpg") })

        // Delete removes DB record and photo file
        repository.deletePerson(person)
        assertFalse(File(person.photoPath).exists())
        assertEquals(0, repository.allPeople.first().size)
    }
}
