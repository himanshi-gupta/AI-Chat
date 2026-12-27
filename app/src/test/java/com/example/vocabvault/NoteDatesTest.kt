package com.example.vocabvault

import org.junit.Assert.*
import org.junit.Test

class NoteDatesTest {
    private val day = NoteDate(0,12,28,2026,"")
    private fun note(date: String?) = Note(10, "schedule", "Task for 28 Dec",
        "Task for 28 Dec -\n1) Android Sync at 9 am\n2) Visit Dentist at 4 pm", date, null, "")

    @Test fun matchesSavedScheduleWithoutInventingYear() {
        val dates = note(null).calendarDates()
        assertTrue(dates.isNotEmpty())
        assertTrue(dates.all { it.year == 0 && it.matches(day) })
        assertFalse(dates.any { it.matches(day.copy(day = 29)) })
        assertTrue(note("2025-12-28").calendarDates().none { it.matches(day) })
    }

    @Test fun recognizesEquivalentQueries() {
        listOf("28 Dec", "28 December", "December 28", "28th December 2026", "28/12/2026",
            "2026-12-28", "December 28, 2026", "Plan my day for 28 December 2026 using my notes.").forEach {
            assertTrue(it, datesIn(it).single().matches(day))
        }
    }

    @Test fun rejectsInvalidDaysAndUnrelatedNumbers() {
        listOf("28", "31 February", "2026-02-29", "30/02/2026", "December 30, 2026", "December 2026").forEach {
            assertFalse(it, datesIn(it).any { d -> d.matches(day) })
        }
        assertTrue(datesIn("31 February 2026").isEmpty())
    }

    @Test fun supportsMultipleDatesAndMonthQueries() {
        val rows = datesIn("28 Dec 2026 to 02 Jan 2027")
        assertEquals(2, rows.size)
        assertTrue(rows.first().matches(datesIn("December 2026").single()))
        assertFalse(rows.last().matches(day))
    }

    @Test fun exactDayCanPassWithoutSemanticScore() {
        val hit = SearchHit(10, "Android Sync", null, 0, "28 Dec")
        assertEquals(1, selectSources(listOf(hit), mapOf(10L to note(null)), .99f).size)
    }
}
