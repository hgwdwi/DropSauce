package org.koitharu.kotatsu.legado

import java.text.Normalizer
import java.util.Locale

/** Metadata-only directory search; preserves the original chapter indices. */
internal object OnlineNovelDirectoryQuery {
    enum class Scope { ALL, CACHED }

    private fun normalized(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFKC).trim().lowercase(Locale.ROOT)

    fun select(chapters: List<LegadoCssReader.Chapter>, query: String,
               scope: Scope, cached: Set<String>): List<Int> {
        val term = normalized(query)
        val number = term.toIntOrNull()
        return chapters.indices.filter { index ->
            val chapter = chapters[index]
            (scope == Scope.ALL || chapter.url in cached) &&
                (term.isEmpty() || if (number != null) index + 1 == number
                else normalized(chapter.title).contains(term) ||
                    normalized(chapter.volumeTitle.orEmpty()).contains(term))
        }
    }

    fun initialIndex(matches: List<Int>, current: Int?): Int {
        if (matches.isEmpty() || current == null) return 0
        val exact = matches.indexOf(current)
        if (exact >= 0) return exact
        return matches.indexOfFirst { it >= current }.takeIf { it >= 0 } ?: matches.lastIndex
    }
}
