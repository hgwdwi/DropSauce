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

    private data class Window(val today: LocalDate, val from: Long, val now: Long) {
        fun recent(value: Long?): Boolean = value != null && value > 0 && value in from..now
    }

    private fun window(nowMillis: Long, zone: ZoneId): Window {
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        return Window(today, today.minusDays(6).atStartOfDay(zone).toInstant().toEpochMilli(), nowMillis)
    }

    private fun matches(item: OnlineNovelShelfQuery.Metadata, collection: Collection, window: Window): Boolean {
        val available = item.sourceName != null
        return when (collection) {
            Collection.ALL -> true
            Collection.CONTINUE -> available && item.hasPosition
            Collection.NOT_STARTED -> available && !item.hasPosition
            Collection.RECENT_7_DAYS -> available && item.hasPosition && window.recent(item.updatedAt)
            Collection.ADDED_7_DAYS -> window.recent(item.entry.addedAt)
            Collection.UNGROUPED -> item.entry.group == null
            Collection.SOURCE_UNAVAILABLE -> !available
        }
    }

    fun matches(
        item: OnlineNovelShelfQuery.Metadata,
        collection: Collection,
        nowMillis: Long,
        zone: ZoneId,
    ): Boolean = matches(item, collection, window(nowMillis, zone))

    fun <T> select(
        items: List<T>,
        collection: Collection,
        nowMillis: Long,
        zone: ZoneId,
        metadata: (T) -> OnlineNovelShelfQuery.Metadata,
    ): List<T> {
        val window = window(nowMillis, zone)
        return items.filter { matches(metadata(it), collection, window) }
    }

    /** Collections intentionally overlap; their individual counts must not be summed. */
    fun summarize(
        items: List<OnlineNovelShelfQuery.Metadata>,
        nowMillis: Long,
        zone: ZoneId,
    ): Snapshot {
        val window = window(nowMillis, zone)
        val counts = IntArray(Collection.entries.size)
        for (item in items) {
            counts[Collection.ALL.ordinal]++
            if (item.sourceName == null) {
                counts[Collection.SOURCE_UNAVAILABLE.ordinal]++
            } else if (item.hasPosition) {
                counts[Collection.CONTINUE.ordinal]++
                if (window.recent(item.updatedAt)) counts[Collection.RECENT_7_DAYS.ordinal]++
            } else {
                counts[Collection.NOT_STARTED.ordinal]++
            }
            if (window.recent(item.entry.addedAt)) counts[Collection.ADDED_7_DAYS.ordinal]++
            if (item.entry.group == null) counts[Collection.UNGROUPED.ordinal]++
        }
        return Snapshot(window.today, Collection.entries.associateWith { counts[it.ordinal] })
    }
}
