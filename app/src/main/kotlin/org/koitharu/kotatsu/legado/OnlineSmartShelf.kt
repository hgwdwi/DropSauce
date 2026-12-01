package org.koitharu.kotatsu.legado

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Dynamic collections over existing saved-book metadata, independent of manual groups.
 * A checkpoint only proves a saved position, not that the title was finished or actively read.
 * All windows are local calendar days including today, with future timestamps excluded.
 */
internal object OnlineSmartShelf {
    enum class Collection {
        ALL, CONTINUE, NOT_STARTED, RECENT_7_DAYS, ADDED_7_DAYS, UNGROUPED, SOURCE_UNAVAILABLE,
    }

    data class Snapshot(
        val today: LocalDate,
        val counts: Map<Collection, Int>,
    )

    fun matches(
        item: OnlineNovelShelfQuery.Metadata,
        collection: Collection,
        nowMillis: Long,
        zone: ZoneId,
    ): Boolean {
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val from = today.minusDays(6).atStartOfDay(zone).toInstant().toEpochMilli()
        val available = item.sourceName != null
        fun recent(value: Long?): Boolean = value != null && value > 0 && value in from..nowMillis
        return when (collection) {
            Collection.ALL -> true
            Collection.CONTINUE -> available && item.hasPosition
            Collection.NOT_STARTED -> available && !item.hasPosition
            Collection.RECENT_7_DAYS -> available && item.hasPosition && recent(item.updatedAt)
            Collection.ADDED_7_DAYS -> recent(item.entry.addedAt)
            Collection.UNGROUPED -> item.entry.group == null
            Collection.SOURCE_UNAVAILABLE -> !available
        }
    }

    fun <T> select(
        items: List<T>,
        collection: Collection,
        nowMillis: Long,
        zone: ZoneId,
        metadata: (T) -> OnlineNovelShelfQuery.Metadata,
    ): List<T> = items.filter { matches(metadata(it), collection, nowMillis, zone) }

    /** Collections intentionally overlap; their individual counts must not be summed. */
    fun summarize(
        items: List<OnlineNovelShelfQuery.Metadata>,
        nowMillis: Long,
        zone: ZoneId,
    ): Snapshot = Snapshot(
        Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate(),
        Collection.entries.associateWith { collection ->
            items.count { matches(it, collection, nowMillis, zone) }
        },
    )
}
