package com.example.qrscanner.data.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.qrscanner.domain.model.Person

@Entity(
    tableName = "persons",
    indices = [
        Index(value = ["uniqueIdentifier"], unique = true),
        Index(value = ["lastName", "firstName"]),
    ],
)
data class PersonEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val qrCodeContent: String,
    val firstName: String,
    val lastName: String,
    val dateOfBirth: String,
    val photoPath: String,
    val registrationDate: Long,
    val uniqueIdentifier: String,
)

fun PersonEntity.toDomain(): Person = Person(
    id = id,
    qrCodeContent = qrCodeContent,
    firstName = firstName,
    lastName = lastName,
    dateOfBirth = dateOfBirth,
    photoPath = photoPath,
    registrationDate = registrationDate,
    uniqueIdentifier = uniqueIdentifier,
)

fun Person.toEntity(): PersonEntity = PersonEntity(
    id = id,
    qrCodeContent = qrCodeContent,
    firstName = firstName,
    lastName = lastName,
    dateOfBirth = dateOfBirth,
    photoPath = photoPath,
    registrationDate = registrationDate,
    uniqueIdentifier = uniqueIdentifier,
)
