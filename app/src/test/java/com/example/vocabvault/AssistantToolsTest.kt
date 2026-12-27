package com.example.vocabvault

import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime

class AssistantToolsTest {
    private val now = LocalDateTime.parse("2026-06-01T12:00")
    private fun reminder(time: String) = parseAction("setReminder", buildJsonObject {
        put("message", "Call dentist")
        put("when", time)
    }, now)

    @Test fun blocksUnknownOrIncompleteRequests() {
        listOf("erase", "setReminder", "searchNotes", "createTask").forEach {
            assertThrows(InvalidAction::class.java) { parseAction(it, emptyMap(), now) }
        }
        assertThrows(InvalidAction::class.java) {
            parseAction("createTask", buildJsonObject { put("title", "Call"); put("due", "2027-02-30") }, now)
        }
    }

    @Test fun rejectsInvalidReminderTimes() {
        listOf("yesterday", "2026-05-31T10:00", "2026-06-01T12:00", "2028-01-01T10:00").forEach {
            assertThrows(InvalidAction::class.java) { reminder(it) }
        }
    }

    @Test fun approvalsAreIndependent() = runBlocking {
        val gate = ApprovalGate()
        assertTrue(gate.allow(AssistantAction.Search("bill")))
        assertNull(gate.pending.value)
        val add = async(start = CoroutineStart.UNDISPATCHED) { gate.allow(AssistantAction.Add("Call", null)) }
        assertFalse(add.isCompleted)
        gate.pending.value!!.answer.complete(false)
        assertFalse(add.await())
        val alarm = async(start = CoroutineStart.UNDISPATCHED) { gate.allow(reminder("2026-06-02T09:00")) }
        assertFalse(alarm.isCompleted)
        gate.pending.value!!.answer.complete(true)
        assertTrue(alarm.await())
        assertNull(gate.pending.value)
    }

    @Test fun sameTimeAndMessageGiveOneKey() {
        assertEquals(reminderKey(" Pay rent", now), reminderKey("pay rent", now))
        assertNotEquals(reminderKey("pay rent", now), reminderKey("pay rent", now.plusDays(1)))
    }
}
