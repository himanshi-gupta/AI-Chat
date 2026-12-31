package com.example.vocabvault

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ExamJudgeTest {
    private val pass = Verdict("Supported", true, true, true)
    private val fail = pass.copy(faithful = false)
    private val checks = traps.map { if (it.expected) pass else fail }
    private val rows = examCases.mapIndexed { i, c ->
        if (c.kind == ExamKind.Refuse) Mark(c, "Missing", null, refused = true)
        else Mark(c, "Answer $i", if (i == 0) "Wrong note" else null, answered = true)
    }

    @Test fun strictVerdicts() {
        assertFalse(pass.copy(clear = false).passed)
        assertFalse(pass.copy(answersIt = false).passed)
        assertFalse(fail.passed)
        assertEquals(pass, parseVerdict("""{"reason":"Supported","faithful":true,"answersIt":true,"clear":true}"""))
        assertTrue(runCatching { parseVerdict("{}") }.isFailure)
    }

    @Test fun carelessJudgeBlocked() = runBlocking {
        var state = JudgeState()
        testJudge({ _, _ -> pass }, 0) { state = state.copy(checks = it) }
        assertEquals(2, state.correct)
        assertFalse(state.ready)
        assertTrue(runCatching { judgeRows(state, { _, _ -> pass }, 0) { _, _ -> } }.isFailure)
    }

    @Test fun onlyGradePassingAnswersForFinalScore() = runBlocking {
        var state = JudgeState(checks = checks, rows = rows)
        judgeRows(state, { _, _ -> fail }, 0) { q, result ->
            state = state.copy(scores = state.scores + (q to result))
        }
        assertTrue(state.complete)
        assertEquals(13, state.scores.size)
        assertEquals(6, state.wordScore - state.caught.size)
    }

    @Test fun compareAndDeduplicate() = runBlocking {
        var state = JudgeState(checks = checks, rows = rows)
        val votes = state.sample.associate { it.case.question to (it != rows.first()) }
        state = state.copy(votes = votes)
        var calls = 0
        judgeRows(state, { q, _ -> calls++; if (q == rows[1].case.question) fail else pass }, 0) { q, v ->
            state = state.copy(scores = state.scores + (q to v))
        }
        assertTrue(state.comparable)
        assertEquals(14, calls)
        assertEquals(listOf(rows.first()), state.disagreements(true))
        assertEquals(listOf(rows[1]), state.disagreements(false))
        assertEquals(listOf(rows[1]), state.caught)
    }

    @Test fun restoreLastRunAndFillMissingSlotsWithRefusals() {
        val file = File.createTempFile("exam", ".jsonl")
        try {
            val history = ExamHistory(file)
            val record = ExamRecord("Test", 20, emptySet(), 100)
            history.save(record)
            assertTrue(history.lastAnswers().isEmpty())
            history.save(record, rows)
            assertEquals(rows, history.lastAnswers())
            val state = JudgeState(rows = rows.take(7) + rows.filter { it.refused })
            assertEquals(3, state.sample.count { it.refused })
        } finally { file.delete() }
    }
}
