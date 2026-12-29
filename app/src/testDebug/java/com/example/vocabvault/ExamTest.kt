package com.example.vocabvault

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ExamTest {
    private val bill = examCases.first()
    private val absent = examCases.first { "Netflix" in it.question }
    private fun reply(text: String, title: String = "Electricity bill") = NotesAnswer.Grounded(
        text, listOf(Proof(NoteSource(1, 1L, title, null, text), text))
    )

    @Test fun fixedSet() {
        assertEquals(listOf(10, 6, 4), ExamKind.entries.map { kind -> examCases.count { it.kind == kind } })
        assertEquals(25, (examCases + extraCases).distinctBy { it.question }.size)
        assertTrue((examCases + extraCases).all { c -> c.cite == null || examNotes.any { it.title == c.cite } })
    }

    @Test fun commaAndAlternative() {
        assertNull(gradeExam(bill, reply("Rs 1,840.")).failure)
        assertNull(gradeExam(examCases[2], reply("At 5pm.", "Dentist")).failure)
    }

    @Test fun wrongSourceAndLongerNumberFail() {
        assertNotNull(gradeExam(bill, reply("Rs 1840", "Rent")).failure)
        assertNotNull(gradeExam(bill, reply("Rs 18400")).failure)
    }

    @Test fun refusalDependsOnQuestion() {
        val missing = NotesAnswer.Missing("Not found")
        assertNull(gradeExam(absent, missing).failure)
        assertNotNull(gradeExam(bill, missing).failure)
        assertNotNull(gradeExam(absent, reply("A made-up password")).failure)
    }

    @Test fun inventedCitationDoesNotEarnARefusalPoint() {
        val rejected = checkAnswer("""{"found":true,"answer":"123","citations":[{"source":8,"quote":"123"}]}""",
            emptyList())
        assertNotNull(gradeExam(absent, rejected).failure)
    }

    @Test fun networkErrorCannotPass() = runBlocking {
        val marks = takeExam(listOf(absent, bill), 0) { if (it == absent.question) error("quota") else reply("1840") }
        assertNotNull(marks.first().failure)
        assertNull(marks.last().failure)
    }

    @Test fun historyAndRegressions() {
        val file = File.createTempFile("exam", ".jsonl")
        try {
            val history = ExamHistory(file)
            val record = ExamRecord("Baseline", 20, setOf(bill.question), 80)
            history.save(record)
            history.save(record.copy(label = "Second"))
            assertEquals(2, history.read().size)
            val rows = listOf(Mark(bill, "", "Wrong", ms = 40), Mark(absent, "", "Wrong", ms = 80))
            assertEquals(60L, medianTime(rows))
            assertEquals(listOf(rows.first()), regressions(rows, history.read().first().passed))
        } finally { file.delete() }
    }
}
