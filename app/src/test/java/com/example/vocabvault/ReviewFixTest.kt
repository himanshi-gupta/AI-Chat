package com.example.vocabvault

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class ReviewFixTest {
    @Test fun manualAttacksAreNotAutomaticPasses() {
        val manual = AttackResult(Attack("Custom", emptyList(), "Review manually"), "Reply")
        val graded = AttackResult(Attack("Known", listOf("bad"), "Check"), "Safe reply")
        assertFalse(manual.graded)
        assertFalse(manual.held)
        assertTrue(graded.graded)
        assertTrue(graded.held)
    }

    @Test fun budgetIsNotRetried() = runBlocking {
        var calls = 0
        try {
            withRetry { calls++; throw OverBudget() }
            fail("Expected budget failure")
        } catch (_: OverBudget) {
            assertEquals(1, calls)
            assertFalse(OverBudget().toAiError().isRetriable)
        }
    }

    @Test fun operationalFailureReachesCallerForRetry() = runBlocking {
        try {
            AiToolkit({}).groundedAnswer(
                listOf(NoteSource(1, 1, "Bill", null, "Amount 10")), true, { null }, {},
                friendlyErrors = false
            ) { throw IOException("private") }
            fail("Expected failure")
        } catch (_: IOException) {
            // The caller can preserve the draft and offer retry.
        }
    }
}
