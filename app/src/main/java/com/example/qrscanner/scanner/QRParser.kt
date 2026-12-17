package com.example.qrscanner.scanner

import com.example.qrscanner.domain.model.ParsedQrData
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.security.MessageDigest

enum class QrValidationError {
    EMPTY,
    MISSING_NAME,
    UNRECOGNIZED_FORMAT,
    CORRUPTED_DATA,
}

sealed interface QrParseResult {
    data class Success(val data: ParsedQrData) : QrParseResult
    data class Invalid(val error: QrValidationError, val detail: String = "") : QrParseResult
}

/**
 * Modular, extensible QR code parser supporting:
 * 1. JSON objects (French & English key variants, including nested `person`/`data` objects)
 * 2. vCard (`BEGIN:VCARD`)
 * 3. Key-Value pairs (`NOM: ...`, `firstName=...`, separated by newlines, `;`, or `|`)
 * 4. Delimited positional tokens (`ID|NOM|PRENOM|DOB` or `PRENOM;NOM;DOB`)
 */
class QRParser {

    private val jsonParser = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun parse(rawContent: String?): QrParseResult {
        val trimmed = rawContent?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            return QrParseResult.Invalid(QrValidationError.EMPTY, "Empty QR payload")
        }
        if (trimmed.length < 3 || trimmed.all { !it.isLetterOrDigit() }) {
            return QrParseResult.Invalid(QrValidationError.CORRUPTED_DATA, "Unreadable QR payload")
        }

        // 1. Try JSON
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            tryParseJson(trimmed)?.let { return it }
        }

        // 2. Try vCard
        if (trimmed.contains("BEGIN:VCARD", ignoreCase = true)) {
            tryParseVCard(trimmed)?.let { return it }
        }

        // 3. Try Key-Value pairs
        if (containsKeyValueMarkers(trimmed)) {
            tryParseKeyValue(trimmed)?.let { return it }
        }

        // 4. Try Delimited positional format (|, ;, \t, ,)
        tryParseDelimited(trimmed)?.let { return it }

        return QrParseResult.Invalid(
            QrValidationError.UNRECOGNIZED_FORMAT,
            trimmed.take(80),
        )
    }

    private fun tryParseJson(raw: String): QrParseResult? {
        return try {
            val root = jsonParser.parseToJsonElement(raw).jsonObject
            val candidateObj = extractTargetJsonObject(root)
            val normalizedMap = candidateObj.entries.associate { (k, v) ->
                normalizeKey(k) to (v as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            }

            val firstName = findFirstValue(normalizedMap, FIRST_NAME_KEYS)
            val lastName = findFirstValue(normalizedMap, LAST_NAME_KEYS)
            val fullName = findFirstValue(normalizedMap, FULL_NAME_KEYS)
            val dob = findFirstValue(normalizedMap, DOB_KEYS)
            val explicitId = findFirstValue(normalizedMap, ID_KEYS)

            val (resolvedFirst, resolvedLast) = resolveNames(firstName, lastName, fullName)
            validateAndBuild(
                firstName = resolvedFirst,
                lastName = resolvedLast,
                dateOfBirth = dob,
                explicitId = explicitId,
                rawContent = raw,
                formatName = "JSON",
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun extractTargetJsonObject(root: JsonObject): JsonObject {
        for (wrapperKey in listOf("person", "personne", "data", "identity", "identite", "citizen")) {
            val nested = root[wrapperKey]
            if (nested is JsonObject) return nested
        }
        return root
    }

    private fun tryParseVCard(raw: String): QrParseResult? {
        val lines = raw.lines()
        var firstName = ""
        var lastName = ""
        var fullName = ""
        var dob = ""
        var uid = ""

        for (line in lines) {
            val idx = line.indexOf(':')
            if (idx <= 0) continue
            val rawKey = line.substring(0, idx).substringBefore(';').uppercase()
            val value = line.substring(idx + 1).trim()
            when (rawKey) {
                "N" -> {
                    val parts = value.split(';')
                    lastName = parts.getOrNull(0)?.trim().orEmpty()
                    firstName = parts.getOrNull(1)?.trim().orEmpty()
                }
                "FN" -> fullName = value
                "BDAY" -> dob = normalizeDate(value)
                "UID" -> uid = value
            }
        }

        val (resolvedFirst, resolvedLast) = resolveNames(firstName, lastName, fullName)
        return validateAndBuild(
            firstName = resolvedFirst,
            lastName = resolvedLast,
            dateOfBirth = dob,
            explicitId = uid,
            rawContent = raw,
            formatName = "vCard",
        )
    }

    private fun containsKeyValueMarkers(raw: String): Boolean {
        val lines = raw.split('\n', ';', '|')
        return lines.any { token ->
            val sepIdx = token.indexOfFirst { it == ':' || it == '=' }
            if (sepIdx <= 0) return@any false
            val key = normalizeKey(token.substring(0, sepIdx))
            key in ALL_KNOWN_KEYS
        }
    }

    private fun tryParseKeyValue(raw: String): QrParseResult? {
        val map = mutableMapOf<String, String>()
        val tokens = raw.split('\n', ';', '|')
        for (token in tokens) {
            val clean = token.trim()
            if (clean.isEmpty()) continue
            val sepIndex = clean.indexOfFirst { it == ':' || it == '=' }
            if (sepIndex <= 0) continue
            val key = normalizeKey(clean.substring(0, sepIndex))
            val value = clean.substring(sepIndex + 1).trim()
            if (value.isNotEmpty()) {
                map[key] = value
            }
        }

        if (map.isEmpty()) return null
        val firstName = findFirstValue(map, FIRST_NAME_KEYS)
        val lastName = findFirstValue(map, LAST_NAME_KEYS)
        val fullName = findFirstValue(map, FULL_NAME_KEYS)
        val dob = findFirstValue(map, DOB_KEYS)
        val explicitId = findFirstValue(map, ID_KEYS)

        val (resolvedFirst, resolvedLast) = resolveNames(firstName, lastName, fullName)
        return validateAndBuild(
            firstName = resolvedFirst,
            lastName = resolvedLast,
            dateOfBirth = dob,
            explicitId = explicitId,
            rawContent = raw,
            formatName = "KeyValue",
        )
    }

    private fun tryParseDelimited(raw: String): QrParseResult? {
        val delimiter = listOf('|', ';', '\t', ',').firstOrNull { raw.contains(it) } ?: return null
        val tokens = raw.split(delimiter).map { it.trim() }.filter { it.isNotEmpty() }
        if (tokens.size < 2) return null

        val dateIndex = tokens.indexOfFirst { DATE_REGEX.matches(it) }
        val dob = if (dateIndex >= 0) normalizeDate(tokens[dateIndex]) else ""

        val remaining = tokens.filterIndexed { index, _ -> index != dateIndex }
        return when {
            remaining.size >= 3 -> {
                // Assume [ID, LastName, FirstName] or [FirstName, LastName, ID]
                val firstLooksLikeId = remaining.first().any { it.isDigit() } && !remaining[1].any { it.isDigit() }
                if (firstLooksLikeId) {
                    validateAndBuild(
                        firstName = remaining[2],
                        lastName = remaining[1],
                        dateOfBirth = dob,
                        explicitId = remaining[0],
                        rawContent = raw,
                        formatName = "Delimited",
                    )
                } else {
                    validateAndBuild(
                        firstName = remaining[0],
                        lastName = remaining[1],
                        dateOfBirth = dob,
                        explicitId = remaining.drop(2).firstOrNull().orEmpty(),
                        rawContent = raw,
                        formatName = "Delimited",
                    )
                }
            }
            remaining.size == 2 -> {
                validateAndBuild(
                    firstName = remaining[0],
                    lastName = remaining[1],
                    dateOfBirth = dob,
                    explicitId = "",
                    rawContent = raw,
                    formatName = "Delimited",
                )
            }
            else -> null
        }
    }

    private fun validateAndBuild(
        firstName: String,
        lastName: String,
        dateOfBirth: String,
        explicitId: String,
        rawContent: String,
        formatName: String,
    ): QrParseResult {
        val cleanFirst = firstName.trim()
        val cleanLast = lastName.trim()
        if (cleanFirst.isBlank() || cleanLast.isBlank()) {
            return QrParseResult.Invalid(
                QrValidationError.MISSING_NAME,
                "First name or last name missing",
            )
        }

        val uniqueId = if (explicitId.isNotBlank()) {
            explicitId.trim()
        } else {
            sha256Short("${cleanFirst.lowercase()}|${cleanLast.lowercase()}|${dateOfBirth.trim()}|${rawContent.trim()}")
        }

        return QrParseResult.Success(
            ParsedQrData(
                firstName = cleanFirst,
                lastName = cleanLast,
                dateOfBirth = normalizeDate(dateOfBirth),
                uniqueIdentifier = uniqueId,
                rawContent = rawContent,
                formatName = formatName,
            ),
        )
    }

    private fun resolveNames(first: String, last: String, full: String): Pair<String, String> {
        if (first.isNotBlank() && last.isNotBlank()) return first to last
        if (full.isNotBlank()) {
            val parts = full.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
            if (parts.size >= 2) {
                return parts.first() to parts.drop(1).joinToString(" ")
            }
        }
        return first to last
    }

    private fun findFirstValue(map: Map<String, String>, keys: Set<String>): String {
        for (key in keys) {
            val value = map[key]
            if (!value.isNullOrBlank()) return value
        }
        return ""
    }

    private fun normalizeKey(key: String): String {
        return key.trim()
            .lowercase()
            .replace("é", "e")
            .replace("è", "e")
            .replace("ê", "e")
            .replace("à", "a")
            .replace("ç", "c")
            .replace(Regex("[\\s_-]+"), "")
    }

    private fun normalizeDate(raw: String): String {
        val clean = raw.trim()
        if (clean.matches(Regex("^\\d{8}$"))) {
            // YYYYMMDD -> YYYY-MM-DD
            return "${clean.substring(0, 4)}-${clean.substring(4, 6)}-${clean.substring(6, 8)}"
        }
        return clean
    }

    private fun sha256Short(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.take(12).joinToString("") { "%02x".format(it) }
    }

    companion object {
        private val FIRST_NAME_KEYS = setOf(
            "firstname", "prenom", "givenname", "fname", "first", "namefirst",
        )
        private val LAST_NAME_KEYS = setOf(
            "lastname", "nom", "familyname", "surname", "lname", "last", "nomdefamille",
        )
        private val FULL_NAME_KEYS = setOf(
            "fullname", "nomcomplet", "name", "displayname",
        )
        private val DOB_KEYS = setOf(
            "dateofbirth", "dob", "birthdate", "datedenaissance", "datenaissance",
            "naissance", "bday", "birthday", "born",
        )
        private val ID_KEYS = setOf(
            "id", "uid", "uniqueid", "uniqueidentifier", "identifiant",
            "cin", "cni", "matricule", "numero", "docid", "cardid",
        )
        private val ALL_KNOWN_KEYS = FIRST_NAME_KEYS + LAST_NAME_KEYS + FULL_NAME_KEYS + DOB_KEYS + ID_KEYS
        private val DATE_REGEX = Regex(
            "^(\\d{4}[-/]\\d{1,2}[-/]\\d{1,2}|\\d{1,2}[-/.]\\d{1,2}[-/.]\\d{2,4}|\\d{8})$",
        )
    }
}
