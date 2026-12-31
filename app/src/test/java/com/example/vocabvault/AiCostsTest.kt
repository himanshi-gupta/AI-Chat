package com.example.vocabvault

import org.junit.Assert.*
import org.junit.Test

class AiCostsTest {
    @Test fun cachedAndThinkingTokens() {
        val c = costOf("Ask", CLOUD_MODEL, 1000, 400, 100)
        assertEquals(.000442, c.usd, .000000001)
        assertEquals(400, c.cached)
    }
    @Test fun invalidCachedCountIsClamped() {
        assertEquals(10, costOf("Ask", CLOUD_MODEL, 10, 50, 0).cached)
        assertTrue(runCatching { costOf("Ask", "unknown", 1, 0, 1) }.isFailure)
    }
}
