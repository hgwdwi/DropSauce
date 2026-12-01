package org.koitharu.kotatsu.legado

import java.util.Locale

/** Pure local query over shelf metadata; never triggers a source request. */
internal object OnlineNovelShelfQuery {
    enum class Status { ALL, HAS_POSITION, NO_POSITION, UNAVAILABLE }
    enum class Sort { RECENT, ADDED, TITLE, AUTHOR }
    enum class CacheEvidence { UNKNOWN, PRESENT, ABSENT }
    enum class CacheFilter { ALL, PRESENT, ABSENT, UNKNOWN }

    data class Metadata(
        val entry: OnlineNovelShelfStore.Entry,
        val sourceName: String?,
        val hasPosition: Boolean,
        val updatedAt: Long?,
        val resumeCache: CacheEvidence = CacheEvidence.UNKNOWN,
    )

    private data class Ranked<T>(
        val item: T,
        val metadata: Metadata,
        val titleKey: String,
        val authorKey: String,
    )

    /** group == null: all groups; group == "": ungrouped. */
    fun <T> select(
        items: List<T>,
        query: String,
        status: Status,
        sort: Sort,
        group: String?,
        label: String? = null,
        cache: CacheFilter = CacheFilter.ALL,
        metadata: (T) -> Metadata,
    ): List<T> {
        val term = query.trim()
        val matching = ArrayList<Ranked<T>>()
        for (item in items) {
            val m = metadata(item)
            val e = m.entry
            if (!when (cache) {
                CacheFilter.ALL -> true
                CacheFilter.PRESENT -> m.resumeCache == CacheEvidence.PRESENT
                CacheFilter.ABSENT -> m.resumeCache == CacheEvidence.ABSENT
                CacheFilter.UNKNOWN -> m.resumeCache == CacheEvidence.UNKNOWN
            }) continue
            if (label != null && (if (label.isEmpty()) e.labels.isNotEmpty() else label !in e.labels)) continue
            if (group != null && e.group.orEmpty() != group) continue
            if (!when (status) {
                Status.ALL -> true
                Status.HAS_POSITION -> m.hasPosition
                Status.NO_POSITION -> !m.hasPosition
                Status.UNAVAILABLE -> m.sourceName == null
            }) continue
            // Preserve Kotlin's Unicode ignoreCase behavior; lowercasing the search text would not be equivalent.
            if (term.isNotEmpty() && !e.title.contains(term, ignoreCase = true) &&
                e.author?.contains(term, ignoreCase = true) != true &&
                m.sourceName?.contains(term, ignoreCase = true) != true &&
                e.group?.contains(term, ignoreCase = true) != true &&
                e.labels.none { it.contains(term, ignoreCase = true) }) continue
            matching.add(Ranked(item, m, e.title.lowercase(Locale.ROOT),
                if (sort == Sort.AUTHOR) e.author.orEmpty().lowercase(Locale.ROOT) else ""))
        }
        val order: Comparator<Ranked<T>> = when (sort) {
            Sort.RECENT -> compareByDescending { it.metadata.updatedAt ?: 0L }
            Sort.ADDED -> compareByDescending { it.metadata.entry.addedAt }
            Sort.TITLE -> compareBy { it.titleKey }
            Sort.AUTHOR -> compareBy<Ranked<T>> { it.metadata.entry.author.isNullOrBlank() }
                .thenBy { it.authorKey }
        }
        matching.sortWith(order.thenByDescending { it.metadata.entry.addedAt }
            .thenBy { it.titleKey }
            .thenBy { it.metadata.entry.sourceUrl }
            .thenBy { it.metadata.entry.bookUrl })
        return matching.map { it.item }
    }
}
