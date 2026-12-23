package com.example.vocabvault

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.Assert.*
import org.junit.Test

class RouterTest {
    private val good = Conditions(true, true, true, false, false, 0, CloudPolicy.WIFI_ONLY)
    private val short = AiRequest(Kind.SHORT, "hello")
    private val summary = short.copy(kind = Kind.SUMMARY)
    @Test fun taskPreferencesAndOverrides() {
        assertEquals(Where.DEVICE, route(short, good).primary)
        assertEquals(Where.DEVICE, route(short.copy(kind = Kind.JSON), good).primary)
        assertEquals(Where.CLOUD, route(summary, good).primary)
        assertEquals(Where.CLOUD, route(short, good.copy(thermal = 3)).primary)
        assertEquals(Where.CLOUD, route(short, good.copy(powerSave = true)).primary)
        assertEquals(Where.CLOUD, route(short, good.copy(deviceReady = false)).primary)
    }
    @Test fun hardRulesForbidCloudIncludingBackup() {
        for (c in listOf(good.copy(online = false), good.copy(policy = CloudPolicy.NEVER),
                good.copy(metered = true), good.copy(wifi = false))) {
            assertEquals(Where.DEVICE, route(summary, c).primary)
            assertNull(route(summary, c).backup)
            assertNull(route(summary, c.copy(deviceReady = false)).primary)
        }
        assertNull(route(summary.copy(prompt = "x".repeat(3601), privateText = true), good).primary)
    }

    @Test fun privateFailureNeverCallsCloud() = runBlocking {
        val calls = mutableListOf<Where>()
        val events = answer(summary.copy(privateText = true), { good }, RoutingRules(), {
            calls += it
            flow { throw OutOfMemoryError() }
        }, { 0L }, {}).toList()
        assertEquals(listOf(Where.DEVICE), calls)
        assertTrue(events.last() is RouteEvent.Blocked)
    }

    @Test fun clearsPartialAndRelabelsOnFallback() = runBlocking {
        val decisions = mutableListOf<Decision>()
        val events = answer(summary, { good }, RoutingRules(), {
            if (it == Where.CLOUD) flow { emit("half"); error("offline") } else flowOf("complete")
        }, { 0L }, { decisions += it }).toList()
        assertEquals(RouteEvent.Reset, events[2])
        assertTrue((events[3] as RouteEvent.Source).label.startsWith("On this phone"))
        assertEquals(RouteEvent.Piece("complete"), events.last())
        assertTrue(decisions.single().fallback)
    }

    @Test fun lostWifiPreventsCloudFallback() = runBlocking {
        var state = good
        val calls = mutableListOf<Where>()
        answer(short, { state }, RoutingRules(), {
            calls += it
            flow { state = state.copy(wifi = false); error("failed") }
        }, { 0L }, {}).collect()
        assertEquals(listOf(Where.DEVICE), calls)
    }

    @Test fun cancellationDoesNotRetry() = runBlocking {
        val calls = mutableListOf<Where>()
        val started = CompletableDeferred<Unit>()
        val job = launch {
            answer(short, { good }, RoutingRules(), {
                calls += it
                flow { started.complete(Unit); awaitCancellation() }
            }, { 0L }, {}).collect()
        }
        started.await()
        job.cancelAndJoin()
        assertEquals(listOf(Where.DEVICE), calls)
    }
}
