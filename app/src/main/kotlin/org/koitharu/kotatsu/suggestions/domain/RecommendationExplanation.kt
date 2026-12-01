package org.koitharu.kotatsu.suggestions.domain

import org.koitharu.kotatsu.parsers.util.almostEquals

/** Current local preference overlap, not a reconstruction of a previous ranking decision. */
internal object RecommendationExplanation {
    fun matchingTags(candidateTags: Collection<String>, preferences: List<String>, limit: Int = 2): List<String> {
        require(limit >= 0)
        return preferences.asSequence().filter { it.isNotBlank() }
            .distinct().filter { preference ->
                candidateTags.any { it.isNotBlank() && it.almostEquals(preference, 0.4f) }
            }.take(limit).toList()
    }
}
