package com.example.vocabvault

import org.junit.Assert.*
import org.junit.Test

class NoteIndexTest {
    @Test fun missesAreSpecificToEachCutoff() {
        val tests = (1L..4L).map { SearchTest("Question $it", it) }
        val report = SearchReport(SearchMode.Both, tests.zip(listOf(1, 3, 5, null)).toMap(), 2.0)
        assertEquals(tests.drop(1), report.missed(1))
        assertEquals(tests.drop(2), report.missed(3))
        assertEquals(tests.drop(3), report.missed(5))
    }

    @Test fun shortNotesStayWhole() {
        assertEquals(listOf("Board at 5"), chunkText(" Board at 5 "))
        assertTrue(chunkText("  ").isEmpty())
    }

    @Test fun passageBoundariesOverlapAndProgress() {
        val text = "a".repeat(140) + "\n\n" + "b".repeat(230)
        val chunks = chunkText(text, 200)
        assertEquals("a".repeat(140), chunks.first())
        assertTrue(chunks[1].startsWith("a".repeat(98)))
        assertTrue(chunks.all { it.length <= 200 })
        assertTrue(chunks.last().endsWith("b".repeat(100)))
        assertEquals(3, chunkText("x".repeat(400), 200).size)
    }

    @Test fun numbersAndHindiSurvive() {
        assertEquals(setOf("flight", "6e", "9", "दिल्ली"), terms("What is my FLIGHT 6E-9 दिल्ली?"))
    }

    @Test fun vectorsRoundTrip() {
        val data = floatArrayOf(-.4f, .5f, 1f)
        assertArrayEquals(data, data.packVector().readVector(), 0f)
    }

    @Test fun ranksDistinctNotesAndRewardsBothLists() {
        val scores = listOf(
            SearchHit(1,"first",.99f,0), SearchHit(1,"second",.97f,0),
            SearchHit(2,"both",.9f,1), SearchHit(3,"word",.2f,3), SearchHit(4,"semantic",.6f,0))
        assertEquals(listOf(3L, 2L), ranked(scores, SearchMode.Words).map { it.id })
        assertEquals(listOf(1L, 2L, 4L, 3L), ranked(scores, SearchMode.Meaning).map { it.id })
        assertEquals(2L, ranked(scores, SearchMode.Both).first().id)
        assertEquals(5, ranked((1L..12L).map { SearchHit(it,"",.4f,1) }, SearchMode.Both).size)
    }
}
