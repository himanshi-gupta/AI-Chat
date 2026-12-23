package com.example.vocabvault

import java.time.LocalDateTime
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class NoteActionsTest {
    private val now = LocalDateTime.of(2026, 12, 20, 12, 0)
    @Test fun noActionsForDiagramPaidOrExpired() {
        assertTrue(suggestedActions(JSONArray(), now).isEmpty())
        assertTrue(suggestedActions(JSONArray("""[
          {"title":"Pay bill","completed":true},
          {"title":"Board","date":"2026-12-20","time":"11:30"},
          {"title":"Attend","date":"2026-12-19"}]"""), now).isEmpty())
    }
    @Test fun suggestedDatesNeverActivateAlarms() {
        val actions = suggestedActions(JSONArray("""[
          {"title":"Attend wedding","date":"2026-12-21","time":"18:30"},
          {"title":"Buy milk","date":null,"time":null}]"""), now)
        assertEquals(2, actions.size)
        assertEquals("18:30", actions.first().time)
        assertNull(actions.last().date)
        assertTrue(actions.all { it.alarm == null })
    }
    @Test fun storageKeepsDistinctTasksAndAlarmTimes() {
        val tasks = listOf(NoteAction("Bill", alarm = 1900000000000L), NoteAction("Bill", done = true))
        val codec = ActionConverter()
        assertEquals(tasks, codec.decode(codec.encode(tasks)))
        assertNotEquals(tasks.first().id, tasks.last().id)
    }
    @Test fun legacyNotesKeepTasksWithoutAlarms() {
        val note = Note(1, "bill", "Title", "Text", null, null, "One\nTwo")
        assertEquals(listOf("One", "Two"), note.actions().map { it.title })
        assertTrue(note.actions().all { it.alarm == null })
        assertTrue(note.withActions(emptyList()).actions().isEmpty())
    }
}
