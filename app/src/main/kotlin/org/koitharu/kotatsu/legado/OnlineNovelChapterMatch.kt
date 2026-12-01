package org.koitharu.kotatsu.legado

import java.text.Normalizer
import java.util.Locale

/** Suggestions only: titles and volumes do not establish equal text or editions. */
internal object OnlineNovelChapterMatch {
    sealed interface Result {
        data class Unique(val index: Int, val total: Int, val title: String) : Result
        data object Ambiguous : Result
        data object NoMatch : Result
        data object Unavailable : Result
    }

    private fun normalize(value: String?): String =
        Normalizer.normalize(value.orEmpty(), Normalizer.Form.NFKC)
            .trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)

    fun match(title: String, volume: String?, chapters: List<LegadoCssReader.Chapter>): Result {
        val term = normalize(title)
        if (term.isBlank()) return Result.NoMatch
        val named = chapters.indices.filter { normalize(chapters[it].title) == term }
        if (named.isEmpty()) return Result.NoMatch
        val volumeTerm = normalize(volume)
        val candidates = if (volumeTerm.isBlank()) named else {
            val sameVolume = named.filter { normalize(chapters[it].volumeTitle) == volumeTerm }
            if (sameVolume.isNotEmpty()) sameVolume
            else named.filter { normalize(chapters[it].volumeTitle).isBlank() }
        }
        return when (candidates.size) {
            0 -> Result.NoMatch
            1 -> candidates.single().let { Result.Unique(it, chapters.size, chapters[it].title.take(2000)) }
            else -> Result.Ambiguous
        }
    }
}
