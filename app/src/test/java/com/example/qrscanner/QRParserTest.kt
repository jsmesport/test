package com.example.qrscanner

import com.example.qrscanner.scanner.QRParser
import com.example.qrscanner.scanner.QrParseResult
import com.example.qrscanner.scanner.QrValidationError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QRParserTest {

    private val parser = QRParser()

    @Test
    fun `parse french json payload`() {
        val raw = """{"id":"ID-9942","prenom":"Youssef","nom":"El Amrani","date_naissance":"1994-03-21"}"""
        val result = parser.parse(raw)
        assertTrue(result is QrParseResult.Success)
        val data = (result as QrParseResult.Success).data
        assertEquals("Youssef", data.firstName)
        assertEquals("El Amrani", data.lastName)
        assertEquals("1994-03-21", data.dateOfBirth)
        assertEquals("ID-9942", data.uniqueIdentifier)
    }

    @Test
    fun `parse vcard payload`() {
        val raw = """
            BEGIN:VCARD
            VERSION:3.0
            N:Martin;Claire
            BDAY:19881105
            UID:VC-102
            END:VCARD
        """.trimIndent()
        val result = parser.parse(raw)
        assertTrue(result is QrParseResult.Success)
        val data = (result as QrParseResult.Success).data
        assertEquals("Claire", data.firstName)
        assertEquals("Martin", data.lastName)
        assertEquals("1988-11-05", data.dateOfBirth)
        assertEquals("VC-102", data.uniqueIdentifier)
    }

    @Test
    fun `parse key value multiline payload`() {
        val raw = "PRENOM: Nadia\nNOM: Benali\nDATE DE NAISSANCE: 14/07/1996"
        val result = parser.parse(raw)
        assertTrue(result is QrParseResult.Success)
        val data = (result as QrParseResult.Success).data
        assertEquals("Nadia", data.firstName)
        assertEquals("Benali", data.lastName)
        assertEquals("14/07/1996", data.dateOfBirth)
        assertTrue(data.uniqueIdentifier.isNotBlank())
    }

    @Test
    fun `parse pipe delimited payload`() {
        val raw = "CIN7788|Dupont|Lucas|1992-01-30"
        val result = parser.parse(raw)
        assertTrue(result is QrParseResult.Success)
        val data = (result as QrParseResult.Success).data
        assertEquals("Lucas", data.firstName)
        assertEquals("Dupont", data.lastName)
        assertEquals("1992-01-30", data.dateOfBirth)
        assertEquals("CIN7788", data.uniqueIdentifier)
    }

    @Test
    fun `reject empty or missing name payload`() {
        val empty = parser.parse("   ")
        assertTrue(empty is QrParseResult.Invalid)
        assertEquals(QrValidationError.EMPTY, (empty as QrParseResult.Invalid).error)

        val missingName = parser.parse("""{"prenom":"Jean","dob":"1990-01-01"}""")
        assertTrue(missingName is QrParseResult.Invalid)
        assertEquals(QrValidationError.MISSING_NAME, (missingName as QrParseResult.Invalid).error)
    }

    @Test
    fun `different payloads produce different fallback identifiers`() {
        val a = (parser.parse("Alice|Bernard|1990-02-10") as QrParseResult.Success).data
        val b = (parser.parse("Alice|Martin|1990-02-10") as QrParseResult.Success).data
        assertNotEquals(a.uniqueIdentifier, b.uniqueIdentifier)
    }
}
