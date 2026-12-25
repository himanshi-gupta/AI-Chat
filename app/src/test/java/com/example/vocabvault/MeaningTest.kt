package com.example.vocabvault

import org.junit.Assert.*
import org.junit.Test

class MeaningTest {
    @Test fun cosineIgnoresLengthButPreservesDirection() {
        val unit = normalize(floatArrayOf(3f, 4f))
        assertEquals(1f, cosine(unit, normalize(floatArrayOf(6f, 8f))), 0.00001f)
        assertEquals(0f, cosine(unit, normalize(floatArrayOf(-4f, 3f))), 0.00001f)
        assertEquals(-1f, cosine(unit, normalize(floatArrayOf(-3f, -4f))), 0.00001f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsZero() { normalize(floatArrayOf(0f)) }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsDifferentSizes() { dot(floatArrayOf(1f), floatArrayOf(0f, 1f)) }

    @Test fun onlySuggestsLimitForSeparateGroups() {
        fun row(same: Boolean, score: Float) = ResultPair(SentencePair("a", "b", same), score, true)
        val same = listOf(row(true, .8f), row(true, .9f))
        assertNull(gap(same).midpoint)
        assertNull(gap(same + row(false, .85f)).midpoint)
        assertEquals(.6f, gap(same + row(false, .4f) + row(false, .2f)).midpoint!!, .00001f)
    }

    @Test fun closestSkipsSelfAndWeakScoresAndLimitsToThree() {
        val scores = (1L..6L).map { Note(it, "", "Note", "", null, null, "") to it / 10f }
        assertEquals(listOf(5L, 4L, 3L), closestNotes(scores, 6L, .1f).map { it.first.id })
        assertEquals(listOf(5L), closestNotes(scores, 6L, .5f).map { it.first.id })
    }
}
