package org.koitharu.kotatsu.suggestions.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class RecommendationExplanationTest {
    @Test fun matchingInterestsAreLimitedAndDeduplicated() {
        assertEquals(listOf("fantasy"), RecommendationExplanation.matchingTags(
            listOf("fantasy"), listOf("fantasy", "fantasy"), 2))
        assertEquals(emptyList<String>(), RecommendationExplanation.matchingTags(
            listOf("fantasy"), listOf("fantasy"), 0))
    }

    @Test fun missingEvidenceProducesNoExplanation() {
        assertEquals(emptyList<String>(), RecommendationExplanation.matchingTags(
            emptyList(), listOf("fantasy")))
        assertEquals(emptyList<String>(), RecommendationExplanation.matchingTags(
            listOf("fantasy"), emptyList()))
    }
}
