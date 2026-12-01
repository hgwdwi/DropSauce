package org.koitharu.kotatsu.suggestions.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class RecommendationRankingTest {
    private data class Entry(val id: Int, val source: String, val score: Float)
    private fun select(items: List<Entry>, excluded: Set<Int> = emptySet(), limit: Int = 3) =
        RecommendationRanking.select(items, excluded, limit, 1, { it.id }, { it.source }, { it.score })

    @Test fun excludesSeedsAndKeepsHighestScoringDuplicate() {
        assertEquals(listOf(2, 3), select(listOf(Entry(1,"a",1f), Entry(2,"a",0.8f),
            Entry(2,"a",0.4f), Entry(3,"b",0.6f)), setOf(1)).map { it.id })
    }
    @Test fun quotaPrefersDiversityButFillsAvailableSlots() {
        val items = listOf(Entry(1,"a",1f), Entry(2,"a",0.9f), Entry(3,"a",0.8f), Entry(4,"b",0.5f))
        assertEquals(listOf(1,2,4), select(items).map { it.id })
        assertEquals(emptyList<Entry>(), select(items, limit = 0))
    }
    @Test fun repeatedPreferenceMatchesCannotInflateRelevance() {
        assertEquals(RecommendationRanking.relevance(3,listOf(0),3),
            RecommendationRanking.relevance(3,listOf(0,0,0),3),0f)
        assertEquals(1f, RecommendationRanking.relevance(3,listOf(0,1,2),3),0f)
        assertEquals(0f, RecommendationRanking.relevance(3,listOf(-1),1),0f)
    }
}
