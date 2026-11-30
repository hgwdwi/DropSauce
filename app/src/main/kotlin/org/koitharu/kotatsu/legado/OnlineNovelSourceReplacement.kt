package org.koitharu.kotatsu.legado

import java.text.Normalizer
import java.util.Locale

/** Conservative suggestions only. A matching title/author does not prove identical editions. */
internal object OnlineNovelSourceReplacement {
    enum class Match { TITLE_AND_AUTHOR, TITLE_ONLY }
    data class Candidate(
        val source: LegadoSourcePreflight.Inspection,
        val book: LegadoCssReader.Book,
        val match: Match,
    )

    private fun normalized(value: String?): String =
        Normalizer.normalize(value.orEmpty(), Normalizer.Form.NFKC)
            .trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)

    fun match(entry: OnlineNovelShelfStore.Entry, report: LegadoBatchSearch.Result): List<Candidate> {
        val title = normalized(entry.title)
        val author = normalized(entry.author)
        return report.probes.flatMap { probe ->
            if (!probe.source.enabled || !probe.source.supportedSubset) return@flatMap emptyList()
            probe.books.mapNotNull { book ->
                if (book.variables.isNotEmpty() || normalized(book.title) != title ||
                    (probe.source.url == entry.sourceUrl && book.url == entry.bookUrl)) return@mapNotNull null
                val candidateAuthor = normalized(book.author)
                if (author.isNotEmpty() && candidateAuthor.isNotEmpty() && author != candidateAuthor) return@mapNotNull null
                Candidate(probe.source, book, if (author.isNotEmpty() && author == candidateAuthor)
                    Match.TITLE_AND_AUTHOR else Match.TITLE_ONLY)
            }
        }.distinctBy { it.source.url to it.book.url }.sortedBy { it.match.ordinal }
    }
}
