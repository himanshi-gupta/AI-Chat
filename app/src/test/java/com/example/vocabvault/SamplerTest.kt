package com.example.vocabvault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SamplerTest {

    @Test
    fun probabilities_addUpToOne() {
        val temperatures = listOf(0.1, 0.5, 1.0, 1.5, 2.0)
        for (temp in temperatures) {
            val probs = Sampler.probabilities(Sampler.scores, temp)
            val sum = probs.values.sum()
            assertEquals(1.0, sum, 1e-6)
        }
    }

    @Test
    fun shortlistProbabilities_addUpToOne() {
        val rawProbs = Sampler.probabilities(Sampler.scores, 1.0)
        val shortlisted = Sampler.shortlist(rawProbs, topK = 3, topP = 0.8)
        val sum = shortlisted.values.sum()
        assertEquals(1.0, sum, 1e-6)
    }

    @Test
    fun topK1_alwaysPicksFlexible() {
        val rawProbs = Sampler.probabilities(Sampler.scores, 1.0)
        val shortlisted = Sampler.shortlist(rawProbs, topK = 1, topP = 1.0)

        assertEquals(1, shortlisted.size)
        assertTrue(shortlisted.containsKey("flexible"))
        assertEquals(1.0, shortlisted["flexible"]!!, 1e-6)

        repeat(100) {
            val word = Sampler.pick(shortlisted)
            assertEquals("flexible", word)
        }
    }
}
