package com.example.qrscanner.data.repository

import android.graphics.Bitmap
import com.example.qrscanner.data.dao.PersonDao
import com.example.qrscanner.data.entity.toDomain
import com.example.qrscanner.data.entity.toEntity
import com.example.qrscanner.data.storage.PhotoStorageManager
import com.example.qrscanner.domain.model.ParsedQrData
import com.example.qrscanner.domain.model.Person
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class PersonRepository(
    private val personDao: PersonDao,
    private val photoStorageManager: PhotoStorageManager,
) {
    val allPeople: Flow<List<Person>> = personDao.observeAllPeople().map { entities ->
        entities.map { it.toDomain() }
    }

    val registeredCount: Flow<Int> = personDao.observeCount()

    fun observePersonById(id: Long): Flow<Person?> =
        personDao.observePersonById(id).map { it?.toDomain() }

    suspend fun getAllPeopleOnce(): List<Person> =
        personDao.getAllPeopleOnce().map { it.toDomain() }

    suspend fun findDuplicate(uniqueIdentifier: String, qrContent: String): Person? {
        return personDao.findByUniqueIdentifier(uniqueIdentifier)?.toDomain()
            ?: personDao.findByQrContent(qrContent)?.toDomain()
    }

    suspend fun registerPerson(
        parsedData: ParsedQrData,
        firstName: String,
        lastName: String,
        dateOfBirth: String,
        portraitBitmap: Bitmap,
    ): Result<Person> {
        var savedPhotoPath: String? = null
        return try {
            val existing = findDuplicate(parsedData.uniqueIdentifier, parsedData.rawContent)
            if (existing != null) {
                return Result.failure(DuplicatePersonException(existing))
            }

            savedPhotoPath = photoStorageManager.savePortraitBitmap(portraitBitmap)
            val now = System.currentTimeMillis()
            val entity = Person(
                qrCodeContent = parsedData.rawContent,
                firstName = firstName.trim(),
                lastName = lastName.trim(),
                dateOfBirth = dateOfBirth.trim(),
                photoPath = savedPhotoPath,
                registrationDate = now,
                uniqueIdentifier = parsedData.uniqueIdentifier,
            ).toEntity()

            val insertedId = personDao.insert(entity)
            Result.success(entity.copy(id = insertedId).toDomain())
        } catch (t: Throwable) {
            if (savedPhotoPath != null) {
                photoStorageManager.deletePhoto(savedPhotoPath)
            }
            Result.failure(t)
        }
    }

    suspend fun updatePerson(person: Person) {
        personDao.update(person.toEntity())
    }

    suspend fun deletePerson(person: Person) {
        personDao.deleteById(person.id)
        photoStorageManager.deletePhoto(person.photoPath)
    }
}

class DuplicatePersonException(val existingPerson: Person) :
    IllegalStateException("Person already registered: ${existingPerson.firstName} ${existingPerson.lastName}")
