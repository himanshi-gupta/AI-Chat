package com.example.vocabvault

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.Assert.*
import org.junit.Test

class InferenceHarnessTest {
    private var now = 0L
    private val harness = InferenceHarness({ now }, { "Wi-Fi" }, { 2 })
    private class Fake(val stream: () -> Flow<String>) : InferenceEngine {
        override val name = "Test, engine"
        override val where = Where.DEVICE
        var calls = 0
        var closed = false
        override suspend fun prepare() = Unit
        override fun generate(prompt: String): Flow<String> {
            calls++
            return stream()
        }
        override suspend fun close() { closed = true }
    }

    @Test fun timesFirstAndLastTextAndExcludesFirstChunk() = runBlocking {
        val engine = Fake { flow {
            emit("")
            now += 100
            emit("abcdefgh")
            now += 500
            emit("1234")
            now += 200
        } }
        val sample = harness.measure(engine, harnessTasks.first(), 1)
        assertEquals(100L, sample.firstMs)
        assertEquals(600L, sample.totalMs)
        assertEquals(2.0, sample.speed)
        assertEquals(3, sample.tokens)
        assertEquals(2, sample.thermal)
    }

    @Test fun discardsOneWarmUpPerTaskAndCloses() = runBlocking {
        val engine = Fake { flowOf("abcd") }
        var report: EngineReport? = null
        harness.run(listOf(engine), 5, {}, { report = it })
        assertEquals(18, engine.calls)
        assertTrue(engine.closed)
        val result = requireNotNull(report)
        assertEquals(15, result.samples.size)
        assertTrue(result.samples.all { it.run > 0 && it.speed == null })
        val csv = listOf(result).toCsv().trim().lines()
        assertEquals(16, csv.size)
        assertTrue(csv[1].startsWith("\"Test, engine\","))
    }

    @Test fun errorsExcludedFromMediansButCounted() {
        val good = listOf(2100L, 410L, 420L, 430L, 450L).map {
            Sample("short", 1, "Wi-Fi", it, it, null, 1, null, 0)
        }
        val stats = TaskStats("device", good + good.first().copy(error = "failure"))
        assertEquals(430L, stats.first)
        assertEquals(2100L, stats.p90)
        assertEquals("1/6", stats.errors)
    }

    @Test fun timeoutEmptyAndOfflineAreErrors() = runBlocking {
        val short = InferenceHarness({ now }, { "Offline" }, { null }, 50)
        val task = harnessTasks.first()
        assertEquals("Timeout", short.measure(Fake { flow { awaitCancellation() } }, task, 1).error)
        assertEquals("Empty reply", harness.measure(Fake { emptyFlow() }, task, 1).error)
        assertEquals("IOException", harness.measure(Fake { throw java.io.IOException() }, task, 1).error)
    }

    @Test fun stopClosesEngineAndSkipsNext() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val engine = Fake { flow { started.complete(Unit); awaitCancellation() } }
        val next = Fake { flowOf("text") }
        val job = launch { harness.run(listOf(engine, next), 5, {}, {}) }
        started.await()
        job.cancelAndJoin()
        assertTrue(engine.closed)
        assertEquals(0, next.calls)
    }

    @Test fun reviewKeepsMeasuredRepliesForEnabledCustomTasksOnly() = runBlocking {
        var index = 0
        val fake = Fake { flowOf("answer ", (++index).toString()) }
        var report: EngineReport? = null
        harness.run(listOf(fake), 3, {}, { report = it }, listOf(
            HarnessTask("Skipped", "Unused", false), HarnessTask("Custom", "Explain Kotlin")
        ))
        val samples = requireNotNull(report).samples
        assertEquals(4, fake.calls)
        assertTrue(samples.all { it.task == "Custom" })
        assertEquals(listOf("answer 2", "answer 3", "answer 4"), samples.map { it.answer })
        assertFalse(listOf(requireNotNull(report)).toCsv().contains("answer 2"))
        assertEquals(875L, listOf(871L, 873L, 875L).percentile(.9))
    }
}
