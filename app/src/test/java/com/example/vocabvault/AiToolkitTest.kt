package com.example.vocabvault

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class AiToolkitTest {
    private val source = NoteSource(1, 12, "Electricity", "2027-01-17", "Amount 1840")
    private val json = """{"found":true,"answer":"Amount 1840","citations":[{"source":1,"quote":"Amount 1840"}]}"""

    @Test fun cachedAnswerSkipsGeneration() = runBlocking {
        val kit = AiToolkit({})
        var calls = 0
        var saved: NotesAnswer.Grounded? = null
        suspend fun ask() = kit.groundedAnswer(listOf(source), true, { saved }, { saved = it }) {
            calls++
            json
        }
        assertTrue(ask() is NotesAnswer.Grounded)
        assertTrue(ask() is NotesAnswer.Grounded)
        assertEquals(1, calls)
    }

    @Test fun budgetAndNetworkFailuresAreLoggedWithoutMessages() = runBlocking {
        val rows = mutableListOf<AiCall>()
        val log = AiLog { { rows += it } }
        val blocked = AiToolkit({ throw OverBudget() })
        val summarize: (String, Long) -> AiCall = { _, ms -> AiCall("test", "fake", ms, AiOutcome.OK) }
        var called = false
        val result = blocked.groundedAnswer(listOf(source), true, { null }, {}) {
            blocked.execute("test", "fake", log, summarize) { called = true; "unused" }
        }
        assertTrue(result is NotesAnswer.Missing)
        assertFalse(called)
        assertEquals(AiOutcome.OVER_BUDGET, rows.last().outcome)
        val kit = AiToolkit({})
        val error = kit.groundedAnswer(listOf(source), true, { null }, {}) {
            kit.execute("test", "fake", log, summarize) { throw java.io.IOException("private text") }
        }
        assertTrue(error is NotesAnswer.Missing)
        assertEquals(AiOutcome.ERROR, rows.last().outcome)
        assertEquals("IOException", rows.last().error)
        assertFalse(rows.last().toString().contains("private text"))
    }

    @Test fun stopsLinksInGroundedAnswers() = runBlocking {
        val result = AiToolkit({}).groundedAnswer(listOf(source), true, { null }, {}) {
            """{"found":true,"answer":"Visit https://example.com","citations":[{"source":1,"quote":"Amount 1840"}]}"""
        }
        assertTrue(result is NotesAnswer.Missing)
        assertTrue((result as NotesAnswer.Missing).reason.contains("link"))
    }
}
