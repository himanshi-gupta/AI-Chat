package com.example.vocabvault

import org.junit.Assert.*
import org.junit.Test

class AskNotesTest {
    private val source = NoteSource(1, 7, "Delhi flight", "2026-11-01", "Seat: 12A. Total Rs. 1,840. Gate 21")
    private fun reply(citations: String) = checkAnswer(
        """{"found":true,"answer":"Seat 12A","citations":[$citations]}""", listOf(source))

    @Test fun filtersWeakMatchesAndNumbersRemainingSources() {
        val note = Note(7, "travel", "Delhi flight", "Seat: 12A", null, null, "")
        val hits = listOf(SearchHit(1, "missing", .9f, 3), SearchHit(7, "Seat: 12A", .4f, 1))
        val notes = mapOf(7L to note)
        assertTrue(selectSources(hits, notes, .7f).isEmpty())
        assertEquals(1, selectSources(hits, notes, .4f).single().number)
        assertEquals(7L, selectSources(listOf(hits.last().copy(words = 2)), notes, .7f).single().id)
    }

    @Test fun preservesSourceWording() {
        val result = reply("""{"source":1,"quote":"seat 12a"}""") as NotesAnswer.Grounded
        assertEquals("Seat: 12A", result.proofs.single().quote)
        assertEquals("Rs. 1,840", verifiedQuote(source, "rs 1 840"))
    }

    @Test fun refusesUnknownSourcesAndFabricatedOrPartialQuotes() {
        for (bad in listOf("", """{"source":9,"quote":"Seat"}""", """{"source":1,"quote":"Seat 14B"}""",
            """{"source":1,"quote":"Gate 2"}""", """{"source":1,"quote":"!!!"}""",
            """{"source":1,"quote":"Seat"},{"source":2,"quote":"Gate"}""")) {
            assertTrue(reply(bad) is NotesAnswer.Missing)
        }
    }

    @Test fun respectsMissingAnswer() {
        assertTrue(checkAnswer("""{"found":false}""", listOf(source)) is NotesAnswer.Missing)
    }

    @Test fun promptLimitsDataToSelectedFields() {
        val prompt = notesPrompt("Where?", listOf(source))
        assertTrue(prompt.contains(source.passage))
        assertTrue(prompt.indexOf("SOURCES") < prompt.indexOf("QUESTION"))
        assertFalse(prompt.contains("photoPath"))
    }
}
