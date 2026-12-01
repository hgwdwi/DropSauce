package org.koitharu.kotatsu.search.domain

import java.text.Normalizer
import java.util.Locale

/** Conservative presentation groups, never edition equivalence or persisted identity. */
internal object UnifiedWorkMatcher {
    private data class Key(val title: String, val author: String, val language: String, val media: SearchMedia)
    private val spaces = Regex("[\\p{Z}\\s]+")

    private fun normalize(value: String?): String =
        Normalizer.normalize(value.orEmpty(), Normalizer.Form.NFKC)
            .replace(spaces, " ").trim().lowercase(Locale.ROOT)

    private fun key(hit: UnifiedSearchHit): Key? {
        if (!hit.canGroup || hit.media == SearchMedia.UNKNOWN) return null
        val title = normalize(hit.title)
        val author = normalize(hit.author)
        val language = normalize(hit.language)
        if (title.isBlank() || author.isBlank() || language in setOf("", "und", "unknown", "all", "mul", "zxx")) return null
        return Key(title, author, language, hit.media)
    }

    fun matches(a: UnifiedSearchHit, b: UnifiedSearchHit): Boolean {
        val k = key(a) ?: return false
        return k == key(b)
    }

    /** Input order and every original payload are preserved. */
    fun <T> group(entries: List<T>, hit: (T) -> UnifiedSearchHit): List<List<T>> {
        val groups = mutableListOf<MutableList<T>>()
        val indices = mutableMapOf<Key, Int>()
        for (entry in entries) {
            val k = key(hit(entry))
            val index = if (k == null) {
                groups.size.also { groups.add(mutableListOf()) }
            } else {
                indices.getOrPut(k) { groups.size.also { groups.add(mutableListOf()) } }
            }
            groups[index].add(entry)
        }
        return groups.map { it.toList() }
    }

    fun groupEntries(entries: List<AggregatedSearchEntry>): List<List<AggregatedSearchEntry>> =
        group(UnifiedSearchAggregation.distinctEntries(entries)) { it.hit }
}
