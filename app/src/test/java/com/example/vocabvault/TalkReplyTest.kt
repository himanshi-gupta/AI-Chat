package com.example.vocabvault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TalkReplyTest {
    private val result = GoalState(voice = true, summary = "Reminder scheduled")

    @Test fun onlyFinishedVoiceRequestsSpeak() {
        assertNull(result.copy(voice = false).talkReply())
        assertNull(result.copy(running = true).talkReply())
        assertEquals(result.summary, result.talkReply())
    }

    @Test fun rejectionOverridesIncorrectSummaryAndPreservesConfirmedChanges() {
        val declined = ActivityLine("Declined · Pay bill", failed = true)
        val state = result.copy(lines = listOf(declined))
        assertEquals(declined.label, state.talkReply())
        assertEquals("Added task. Declined · Pay bill", state.copy(changes = listOf("Added task")).talkReply())
    }
}
