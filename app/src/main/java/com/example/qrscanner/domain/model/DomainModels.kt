package com.example.qrscanner.domain.model

enum class DocumentLayoutMode(val key: String) {
    AUTO("auto"),
    PHOTO_RIGHT("photo_right"),
    PHOTO_LEFT("photo_left"),
    PHOTO_ABOVE("photo_above"),
    PHOTO_BELOW("photo_below");

    companion object {
        fun fromKey(key: String?): DocumentLayoutMode {
            return entries.firstOrNull { it.key == key } ?: AUTO
        }
    }
}

enum class ExtractionConfidence {
    HIGH,
    MEDIUM,
    LOW,
}

enum class SortOrder {
    DATE_DESC,
    DATE_ASC,
    LAST_NAME_ASC,
    FIRST_NAME_ASC,
}

data class Person(
    val id: Long = 0L,
    val qrCodeContent: String,
    val firstName: String,
    val lastName: String,
    val dateOfBirth: String,
    val photoPath: String,
    val registrationDate: Long,
    val uniqueIdentifier: String,
)

data class ParsedQrData(
    val firstName: String,
    val lastName: String,
    val dateOfBirth: String,
    val uniqueIdentifier: String,
    val rawContent: String,
    val formatName: String,
)
