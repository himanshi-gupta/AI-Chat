package com.example.vocabvault

import org.junit.Assert.*
import org.junit.Test

class AiHealthTest {
    @Test fun calculatesRatesAndLatency() {
        val rows = listOf(AiCall("Ask", "model", 100, AiOutcome.OK, usd = .01),
            AiCall("Ask", "model", 3000, AiOutcome.ERROR, error = "Timeout"))
        val h = health(rows)
        assertEquals(2, h.calls)
        assertEquals(.5, h.errorRate, .00001)
        assertEquals(.01, h.usd, .00001)
        assertEquals(0L, health(emptyList()).p90)
    }
}
