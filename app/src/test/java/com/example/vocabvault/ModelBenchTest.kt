package com.example.vocabvault

import org.junit.Assert.*
import org.junit.Test

class ModelBenchTest {
    @Test fun explicitBackendsNeverFallBack() {
        assertEquals(listOf("GPU", "CPU"), BenchBackend.AUTO.attempts)
        assertEquals(listOf("CPU"), BenchBackend.CPU.attempts)
        assertEquals(listOf("GPU"), BenchBackend.GPU.attempts)
    }

    @Test fun timeoutAndErrorAllowTheNextRequest() = kotlinx.coroutines.runBlocking {
        assertTrue(timedRequest(0) { "never" }.isFailure)
        assertTrue(timedRequest<String>(1) { error("invalid") }.isFailure)
        assertEquals("next", timedRequest(1) { "next" }.getOrThrow())
    }

    @Test(expected = kotlinx.coroutines.CancellationException::class)
    fun stopIsNotAProbeFailure() {
        kotlinx.coroutines.runBlocking {
            timedRequest<Unit>(1) { throw kotlinx.coroutines.CancellationException() }
        }
    }

    @Test fun medianRequiresThreeMeasurements() {
        assertEquals(10.3, medianSpeed(listOf(15.0, 3.0, 10.3))!!, 0.001)
        assertNull(medianSpeed(listOf(15.0, null, 10.3)))
    }

    @Test fun acceptsExpectedAnswersAndCommonFormatting() {
        assertEquals(10, probes.size)
        probes.forEach { assertTrue(it.question, it.accepts(it.expected)) }
        assertTrue(probes[0].accepts(" Canberra. "))
        assertTrue(probes[6].accepts("Work Manager"))
        assertFalse(probes[1].accepts("1391"))
        assertFalse(probes[4].accepts("yesterday"))
    }

    @Test fun jsonMustBeTheWholeAnswer() {
        val json = probes[5]
        assertTrue(json.accepts("""{ "ok": true }"""))
        assertFalse(json.accepts("""Here is the answer: {"ok": true}"""))
        assertFalse(json.accepts("""{"ok": false}"""))
    }
}
