package com.example.vocabvault

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Test

class GoalAgentTest {
    @Test fun summaryFormatsHeadingsAndBoldTimes() {
        val result = formatGoalSummary("### Schedule\n* **9 AM** Meeting\n---\nLunch")
        assertEquals("Schedule\n• 9 AM Meeting\n\nLunch", result.text)
        assertEquals(listOf("Schedule", "9 AM"), result.spanStyles.map { result.text.substring(it.start, it.end) })
    }

    private val read = GoalCall("searchNotes", emptyMap())
    private val write = GoalCall("createTask", emptyMap())
    private val done = GoalTurn("Done!", emptyList(), 12)
    private fun turn(vararg calls: GoalCall) = GoalTurn(null, calls.toList(), 10)
    private fun state() = MutableStateFlow(GoalState(goal = "test", running = true))

    @Test fun passesResultsBetweenStepsAndTracksConfirmedChanges() = runBlocking {
        val state = state()
        val turns = listOf(turn(read), turn(write), done).iterator()
        val received = mutableListOf<List<String>>()
        GoalAgent(Brain { results ->
            received.add(results.map { it.first.name })
            turns.next()
        }, { status(it.name, changed = it == write) }).run(state)
        assertEquals(listOf(emptyList(), listOf("searchNotes"), listOf("createTask")), received)
        assertEquals(listOf("createTask"), state.value.changes)
        assertEquals(3, state.value.steps)
        assertEquals(32, state.value.tokens)
        assertFalse(state.value.running)
    }

    @Test fun denialAndDuplicateAreNeverCountedEvenIfModelSaysDone() = runBlocking {
        val state = state()
        val turns = listOf(turn(write, write), done).iterator()
        var count = 0
        GoalAgent(Brain { turns.next() }, {
            if (count++ == 0) status("Declined", failed = true) else status("Already exists")
        }).run(state)
        assertTrue(state.value.changes.isEmpty())
        assertTrue(state.value.lines.any { it.failed })
        assertEquals("Done!", state.value.summary)
    }

    @Test fun repeatedInputStopsBeforeThirdExecution() = runBlocking {
        val state = state()
        var calls = 0
        GoalAgent(Brain { turn(read) }, { calls++; status("read") }).run(state)
        assertEquals(2, calls)
        assertTrue(state.value.summary!!.contains("repeated"))
    }

    @Test fun enforcesBudgets() = runBlocking {
        val state = state()
        GoalAgent(Brain { turn(read) }, { status("read") }, maxSteps = 1).run(state)
        assertEquals(1, state.value.steps)
        val limited = state()
        GoalAgent(Brain { turn(write) }, { error("Must not run") }, maxTokens = 5).run(limited)
        assertTrue(limited.value.summary!!.contains("token"))
    }

    @Test fun cancellationKeepsChangesAndClearsPendingRequest() = runBlocking {
        val state = state()
        val gate = ApprovalGate()
        val agent = GoalAgent(Brain { turn(write, read) }, {
            if (it == read) gate.allow(AssistantAction.Remember("Example preference"))
            status(it.name, changed = true)
        })
        val job = launch(start = CoroutineStart.UNDISPATCHED) { agent.run(state) }
        assertNotNull(gate.pending.value)
        job.cancelAndJoin()
        assertNull(gate.pending.value)
        assertEquals(listOf("createTask"), state.value.changes)
        assertEquals("Stopped by you.", state.value.summary)
    }

    @Test fun networkFailureKeepsConfirmedChanges() = runBlocking {
        val state = state()
        GoalAgent(Brain { if (it.isEmpty()) turn(write) else error("offline") },
            { status("added", changed = true) }).run(state)
        assertEquals(listOf("added"), state.value.changes)
        assertTrue(state.value.lines.last().failed)
    }
}
