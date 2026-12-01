package org.koitharu.kotatsu.search.domain

import org.koitharu.kotatsu.legado.LegadoBatchSearch
import java.text.Normalizer
import java.util.Locale

/** The visible search session is transient and never a replacement for a persisted library key. */
internal object UnifiedSearchSession {
    fun matchesQuery(snapshot: String, current: String): Boolean =
        snapshot.isNotBlank() && snapshot == current.trim()

    fun matchesReport(report: LegadoBatchSearch.Result, current: String, selected: Set<String>): Boolean =
        matchesQuery(report.query, current) && selected == report.probes.map { it.source.url }.toSet()

    private fun normalized(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFKC).trim().lowercase(Locale.ROOT)

    /** Stable title relevance; interleave the two input lists before ranking so ties do not bury one engine. */
    fun rank(query: String, entries: List<AggregatedSearchEntry>): List<AggregatedSearchEntry> {
        val (native, legado) = entries.partition { it.payload is SearchPayload.Native }
        val mixed = ArrayList<AggregatedSearchEntry>(entries.size)
        for (i in 0 until maxOf(native.size, legado.size)) {
            native.getOrNull(i)?.let(mixed::add)
            legado.getOrNull(i)?.let(mixed::add)
        }
        val term = normalized(query)
        return mixed.sortedBy {
            val title = normalized(it.hit.title)
            when {
                title == term -> 0
                title.startsWith(term) -> 1
                term in title -> 2
                else -> 3
            }
        }
    }
}
