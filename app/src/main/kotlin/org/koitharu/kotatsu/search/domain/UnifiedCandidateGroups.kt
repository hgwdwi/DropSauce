package org.koitharu.kotatsu.search.domain

import java.text.Normalizer
import java.util.Locale

internal object UnifiedCandidateGroups {
    enum class Confidence { SINGLE, SAME_METADATA, LANGUAGE_UNVERIFIED }
    data class Group<T>(val entries: List<T>, val confidence: Confidence, val sourceCount: Int)
    private data class Key(val title: String, val author: String, val media: SearchMedia)
    private val spaces = Regex("[\\p{Z}\\s]+")
    private fun normalize(value: String?): String = Normalizer.normalize(value.orEmpty(), Normalizer.Form.NFKC)
        .replace(spaces, " ").trim().lowercase(Locale.ROOT)

    fun language(hit: UnifiedSearchHit): String? = normalize(hit.language)
        .takeUnless { it in setOf("", "und", "unknown", "all", "mul", "zxx", "multi") }

    private fun key(hit: UnifiedSearchHit): Key? {
        val title = normalize(hit.title)
        val author = normalize(hit.author)
        if (!hit.canGroup || hit.media == SearchMedia.UNKNOWN || title.isBlank() || author.isBlank()) return null
        return Key(title, author, hit.media)
    }

    /**
     * Keep different declared languages apart. Unknown language can only join a provisional
     * title/author/media group when there is no conflicting known language in the bucket.
     * All editions remain independently selectable. No persisted IDs or progress are changed.
     */
    fun <T> group(entries: List<T>, hit: (T) -> UnifiedSearchHit): List<Group<T>> {
        val buckets = linkedMapOf<Key, MutableList<IndexedValue<T>>>()
        val output = mutableListOf<Pair<Int, Group<T>>>()
        fun emit(items: List<IndexedValue<T>>) {
            val sources = items.map { hit(it.value).identity.source }.distinct().size
            if (items.size == 1 || sources < 2) {
                items.forEach { output += it.index to Group(listOf(it.value), Confidence.SINGLE, 1) }
                return
            }
            val confidence = if (items.any { language(hit(it.value)) == null }) Confidence.LANGUAGE_UNVERIFIED
                else Confidence.SAME_METADATA
            output += items.first().index to Group(items.map { it.value }, confidence, sources)
        }
        entries.forEachIndexed { index, item ->
            val indexed = IndexedValue(index, item)
            val k = key(hit(item))
            if (k == null) emit(listOf(indexed))
            else buckets.getOrPut(k) { mutableListOf() }.add(indexed)
        }
        for (bucket in buckets.values) {
            val known = bucket.mapNotNull { language(hit(it.value)) }.distinct()
            if (known.size <= 1) emit(bucket)
            else {
                for (lang in known) emit(bucket.filter { language(hit(it.value)) == lang })
                bucket.filter { language(hit(it.value)) == null }.forEach { emit(listOf(it)) }
            }
        }
        return output.sortedBy { it.first }.map { it.second }
    }

    fun groupEntries(entries: List<AggregatedSearchEntry>): List<Group<AggregatedSearchEntry>> =
        group(UnifiedSearchAggregation.distinctEntries(entries)) { it.hit }
}
