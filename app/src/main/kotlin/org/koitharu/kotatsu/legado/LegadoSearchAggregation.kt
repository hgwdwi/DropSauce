package org.koitharu.kotatsu.legado

import java.text.Normalizer
import java.util.Locale

/** Presentation only. A grouped title/author does not establish an identical edition. */
internal object LegadoSearchAggregation {
    enum class Sort { RELEVANCE, TITLE, SOURCES }

    data class Entry(val source: LegadoSourcePreflight.Inspection, val book: LegadoCssReader.Book)
    data class Group(val entries: List<Entry>) {
        val title: String get() = entries.first().book.title
        val author: String? get() = entries.first().book.author
        val sourceCount: Int get() = entries.map { it.source.url }.distinct().size
    }

    private data class Key(val title: String, val author: String, val isolated: Int? = null)

    private fun normalized(value: String?): String =
        Normalizer.normalize(value.orEmpty(), Normalizer.Form.NFKC)
            .trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)

    fun group(report: LegadoBatchSearch.Result, sort: Sort): List<Group> {
        val groups = linkedMapOf<Key, MutableList<Entry>>()
        val seen = HashSet<Pair<String, String>>()
        var isolated = 0
        for (probe in report.probes.take(LegadoBatchSearch.MAX_SOURCES)) {
            if (probe.status != LegadoBatchSearch.Status.RESULTS) continue
            for (book in probe.books.take(LegadoBatchSearch.MAX_BOOKS_PER_SOURCE)) {
                if (!seen.add(probe.source.url to book.url)) continue
                val title = normalized(book.title)
                val author = normalized(book.author)
                // Unknown authors or transient variable-dependent books cannot be safely grouped.
                val key = if (title.isBlank() || author.isBlank() || book.variables.isNotEmpty())
                    Key(title, author, isolated++) else Key(title, author)
                groups.getOrPut(key) { mutableListOf() }.add(Entry(probe.source, book))
            }
        }
        val result = groups.values.map { Group(it.toList()) }
        val query = normalized(report.query)
        val relevance = compareBy<Group> {
            val title = normalized(it.title)
            when {
                title == query -> 0
                query.isNotEmpty() && title.startsWith(query) -> 1
                query.isNotEmpty() && title.contains(query) -> 2
                else -> 3
            }
        }.thenByDescending { it.sourceCount }
        val titleOrder = compareBy<Group> { normalized(it.title) }.thenBy { normalized(it.author) }
        return result.sortedWith(when (sort) {
            Sort.RELEVANCE -> relevance.then(titleOrder)
            Sort.TITLE -> titleOrder
            Sort.SOURCES -> compareByDescending<Group> { it.sourceCount }.then(titleOrder)
        })
    }
}
