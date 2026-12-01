package org.koitharu.kotatsu.legado

import java.util.Locale

/** Pure local query over shelf metadata; never triggers a source request. */
internal object OnlineNovelShelfQuery {
    enum class Status { ALL, HAS_POSITION, NO_POSITION, UNAVAILABLE }
    enum class Sort { RECENT, ADDED, TITLE, AUTHOR }

    data class Metadata(
        val entry: OnlineNovelShelfStore.Entry,
        val sourceName: String?,
        val hasPosition: Boolean,
        val updatedAt: Long?,
    )

    /** group == null: all groups; group == "": ungrouped. */
    fun <T> select(
        items: List<T>,
        query: String,
        status: Status,
        sort: Sort,
        group: String?,
        label: String? = null,
        metadata: (T) -> Metadata,
    ): List<T> {
        val term = query.trim()
        val matching = items.map { it to metadata(it) }.filter { (_, m) ->
            (term.isEmpty() || listOf(m.entry.title, m.entry.author, m.sourceName, m.entry.group)
                .any { it?.contains(term, ignoreCase = true) == true } ||
                m.entry.labels.any { it.contains(term, ignoreCase = true) }) &&
                (label == null || if (label.isEmpty()) m.entry.labels.isEmpty() else label in m.entry.labels) &&
                (group == null || m.entry.group.orEmpty() == group) &&
                when (status) {
                    Status.ALL -> true
                    Status.HAS_POSITION -> m.hasPosition
                    Status.NO_POSITION -> !m.hasPosition
                    Status.UNAVAILABLE -> m.sourceName == null
                }
        }
        val order: Comparator<Pair<T, Metadata>> = when (sort) {
            Sort.RECENT -> compareByDescending { it.second.updatedAt ?: 0L }
            Sort.ADDED -> compareByDescending { it.second.entry.addedAt }
            Sort.TITLE -> compareBy { it.second.entry.title.lowercase(Locale.ROOT) }
            Sort.AUTHOR -> compareBy<Pair<T, Metadata>> { it.second.entry.author.isNullOrBlank() }
                .thenBy { it.second.entry.author.orEmpty().lowercase(Locale.ROOT) }
        }
        return matching.sortedWith(order.thenByDescending { it.second.entry.addedAt }
            .thenBy { it.second.entry.title.lowercase(Locale.ROOT) }
            .thenBy { it.second.entry.sourceUrl }
            .thenBy { it.second.entry.bookUrl }).map { it.first }
    }
}
