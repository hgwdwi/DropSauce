package org.koitharu.kotatsu.alternatives.domain

import java.text.Normalizer
import java.util.Locale

internal object ChapterSwitchMatcher {
    data class Chapter(val id: Long, val title: String?, val number: Float, val volume: Int)
    enum class Confidence { TITLE_AND_NUMBER, TITLE, VOLUME_AND_NUMBER }
    sealed interface Result {
        data class Unique(val chapter: Chapter, val confidence: Confidence) : Result
        data object Ambiguous : Result
        data object NoMatch : Result
    }

    private fun normalize(value: String?): String =
        Normalizer.normalize(value.orEmpty(), Normalizer.Form.NFKC)
            .replace(Regex("[\\p{Z}\\s]+"), " ").trim().lowercase(Locale.ROOT)

    fun sameWorkTitle(a: String, b: String): Boolean =
        normalize(a).let { it.isNotBlank() && it == normalize(b) }

    fun compatibleAuthors(a: Collection<String>, b: Collection<String>): Boolean {
        val left = a.map(::normalize).filter(String::isNotBlank).toSet()
        val right = b.map(::normalize).filter(String::isNotBlank).toSet()
        return left.isEmpty() || right.isEmpty() || left == right
    }

    fun match(old: Chapter, candidates: List<Chapter>): Result {
        val title = normalize(old.title)
        val plausible = candidates.mapNotNull { target ->
            if (old.volume > 0 && target.volume > 0 && old.volume != target.volume) return@mapNotNull null
            val bothNumbers = old.number.isFinite() && target.number.isFinite() && old.number > 0f && target.number > 0f
            if (bothNumbers && old.number != target.number) return@mapNotNull null
            val targetTitle = normalize(target.title)
            val titlesMatch = title.isNotBlank() && targetTitle == title
            val sameNumber = bothNumbers && old.number == target.number
            val sameVolume = old.volume > 0 && target.volume == old.volume
            val confidence = when {
                titlesMatch && sameNumber -> Confidence.TITLE_AND_NUMBER
                titlesMatch -> Confidence.TITLE
                sameNumber && sameVolume && (title.isBlank() || targetTitle.isBlank()) -> Confidence.VOLUME_AND_NUMBER
                else -> return@mapNotNull null
            }
            Result.Unique(target, confidence)
        }
        // Do not choose among overlapping branches or alternative editions on the user's behalf.
        return when (plausible.size) {
            0 -> Result.NoMatch
            1 -> plausible.single()
            else -> Result.Ambiguous
        }
    }
}
