package com.example.vocabvault

import org.junit.Assert.*
import org.junit.Test

class YaadNotesTest {
    private val sample = """{"readable":true,"kind":"bill","title":"Water bill","text":"Pay today",
        "date":null,"amount":null,"todos":["Check meter","Pay"],"unsure":["meter ID"]}"""

    @Test fun categoryAddsInformationWithoutRepeatingTitle() {
        val note = requireNotNull(parsePhoto(sample.replaceFirst("bill", "Boarding Pass")
            .replace("Water bill", "Delhi to Mumbai"))).note
        assertEquals("Boarding Pass", note.categoryLabel())
        assertNull(note.copy(title = "BOARDING-PASS · Delhi").categoryLabel())
        assertNull(note.copy(kind = "other").categoryLabel())
        assertNull(note.copy(kind = "").categoryLabel())
        assertNull(requireNotNull(parsePhoto(sample)).note.categoryLabel())
    }

    @Test fun missingFieldsStayEmpty() {
        val result = requireNotNull(parsePhoto(sample))
        assertNull(result.note.date)
        assertNull(result.note.amount)
        assertEquals("Check meter\nPay", result.note.todos)
        assertEquals(listOf("meter ID"), result.unsure)
    }

    @Test fun unreadableOrBlankCannotBecomeNote() {
        assertNull(parsePhoto("""{"readable":false}"""))
        assertNull(parsePhoto(sample.replace("Pay today", " ")))
        assertNull(parsePhoto(sample.replace("\"Pay today\"", "null")))
    }

    @Test fun invalidFieldsAreDroppedAndFlagged() {
        val result = requireNotNull(parsePhoto(sample.replaceFirst("null", "\"2026-02-29\"").replace("null", "-10")))
        assertNull(result.note.date)
        assertNull(result.note.amount)
        assertTrue(result.unsure.containsAll(listOf("Amount", "Date")))
        assertNull(validAmount("0"))
        assertNull(validAmount("Infinity"))
    }

    @Test fun validDateAndAmountSurvive() {
        val result = requireNotNull(parsePhoto(sample.replaceFirst("null", "\"2028-02-29\"").replace("null", "123.45")))
        assertEquals("2028-02-29", result.note.date)
        assertEquals(123.45, result.note.amount)
    }

    @Test fun photoSpecificFieldsSurviveStorage() {
        val json = sample.dropLast(1) + ""","details":[
            {"key":"Flight","value":"0087"},{"key":"Seat","value":"14A"},
            {"key":"Gate","value":null},{"key":"","value":"unknown"},
            {"key":"Seat","value":"14A"}]}"""
        val fields = requireNotNull(parsePhoto(json)).note.details
        assertEquals(listOf(NoteDetail("Flight", "0087"), NoteDetail("Seat", "14A")), fields)
        val converter = DetailConverter()
        assertEquals(fields, converter.decode(converter.encode(fields)))
        assertTrue(converter.decode("[]").isEmpty())
        assertTrue(requireNotNull(parsePhoto(sample)).note.details.isEmpty())
    }
}
