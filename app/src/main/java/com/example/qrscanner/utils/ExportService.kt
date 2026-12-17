package com.example.qrscanner.utils

import com.example.qrscanner.data.storage.PhotoStorageManager
import com.example.qrscanner.domain.model.Person
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedWriter
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ExportService(
    private val photoStorageManager: PhotoStorageManager,
) {
    private val timestampFormatter = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    suspend fun exportCsv(people: List<Person>, outputStream: OutputStream): Result<Int> =
        withContext(Dispatchers.IO) {
            runCatching {
                val csv = buildCsvContent(people) { person ->
                    photoStorageManager.getPhotoFile(person.photoPath)?.name ?: ""
                }
                outputStream.use { stream ->
                    // UTF-8 BOM for seamless Microsoft Excel compatibility with accents and Arabic
                    stream.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))
                    BufferedWriter(OutputStreamWriter(stream, StandardCharsets.UTF_8)).use { writer ->
                        writer.write(csv)
                        writer.flush()
                    }
                }
                people.size
            }
        }

    suspend fun exportZip(people: List<Person>, outputStream: OutputStream): Result<Int> =
        withContext(Dispatchers.IO) {
            runCatching {
                val relativePhotoPaths = mutableMapOf<Long, String>()
                ZipOutputStream(outputStream).use { zipOut ->
                    for (person in people) {
                        val photoFile = photoStorageManager.getPhotoFile(person.photoPath)
                        if (photoFile != null && photoFile.exists()) {
                            val entryName = buildSafeZipPhotoPath(person)
                            relativePhotoPaths[person.id] = entryName
                            zipOut.putNextEntry(ZipEntry(entryName))
                            photoFile.inputStream().use { input ->
                                input.copyTo(zipOut)
                            }
                            zipOut.closeEntry()
                        }
                    }

                    val csvContent = buildCsvContent(people) { person ->
                        relativePhotoPaths[person.id] ?: ""
                    }
                    zipOut.putNextEntry(ZipEntry("registrations.csv"))
                    zipOut.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))
                    zipOut.write(csvContent.toByteArray(StandardCharsets.UTF_8))
                    zipOut.closeEntry()
                    zipOut.flush()
                }
                people.size
            }
        }

    fun buildCsvContent(
        people: List<Person>,
        photoColumnProvider: (Person) -> String,
    ): String {
        val sb = StringBuilder()
        sb.append("ID;Prenom;Nom;Date_de_naissance;Identifiant_unique;Date_enregistrement;Fichier_photo;Contenu_QR\r\n")
        for (person in people) {
            val formattedDate = synchronized(timestampFormatter) {
                timestampFormatter.format(Date(person.registrationDate))
            }
            val row = listOf(
                person.id.toString(),
                escapeCsvField(person.firstName),
                escapeCsvField(person.lastName),
                escapeCsvField(person.dateOfBirth),
                escapeCsvField(person.uniqueIdentifier),
                escapeCsvField(formattedDate),
                escapeCsvField(photoColumnProvider(person)),
                escapeCsvField(person.qrCodeContent),
            ).joinToString(";")
            sb.append(row).append("\r\n")
        }
        return sb.toString()
    }

    private fun escapeCsvField(raw: String): String {
        val clean = raw.replace("\r\n", " ").replace('\n', ' ').replace('\r', ' ')
        return if (clean.contains(';') || clean.contains('"') || clean.contains(',')) {
            "\"${clean.replace("\"", "\"\"")}\""
        } else {
            clean
        }
    }

    private fun buildSafeZipPhotoPath(person: Person): String {
        val safeLast = person.lastName.replace(Regex("[^A-Za-z0-9_-]"), "_").take(24)
        val safeFirst = person.firstName.replace(Regex("[^A-Za-z0-9_-]"), "_").take(24)
        return "photos/${person.id}_${safeLast}_${safeFirst}.jpg"
    }
}
