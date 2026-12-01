package org.koitharu.kotatsu.legado

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class OnlineSmartShelfTest {
    private val zone = ZoneId.of("Asia/Tokyo")
    private val today = LocalDate.of(2026, 12, 1)
    private val now = today.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
    private val first = today.minusDays(6).atStartOfDay(zone).toInstant().toEpochMilli()

    private fun row(id: String, available: Boolean = true, hasPosition: Boolean = true,
                    updated: Long? = now, added: Long = first, group: String? = null) =
        OnlineNovelShelfQuery.Metadata(
            OnlineNovelShelfStore.Entry("https://example.com", "a".repeat(64),
                "https://example.com/book/$id", id, null, added, group),
            if (available) "Fixture" else null, hasPosition, updated,
        )

    @Test fun availabilityAndCheckpointAreIndependent() {
        val items = listOf(row("a"), row("b", hasPosition = false, updated = null),
            row("c", available = false))
        val result = OnlineSmartShelf.summarize(items, now, zone)
        assertEquals(3, result.counts[OnlineSmartShelf.Collection.ALL])
        assertEquals(1, result.counts[OnlineSmartShelf.Collection.CONTINUE])
        assertEquals(1, result.counts[OnlineSmartShelf.Collection.NOT_STARTED])
        assertEquals(1, result.counts[OnlineSmartShelf.Collection.SOURCE_UNAVAILABLE])
    }

    @Test fun recentUsesInclusiveSevenCivilDaysAndExcludesFuture() {
        val items = listOf(row("edge", updated = first), row("old", updated = first - 1),
            row("future", updated = now + 1), row("missing", updated = null),
            row("unavailable", available = false), row("noPosition", hasPosition = false))
        val selected = OnlineSmartShelf.select(items, OnlineSmartShelf.Collection.RECENT_7_DAYS,
            now, zone) { it }
        assertEquals(listOf("edge"), selected.map { it.entry.title })
    }

    @Test fun addedAndUngroupedDoNotRequireAvailableSource() {
        val item = row("a", available = false)
        assertTrue(OnlineSmartShelf.matches(item, OnlineSmartShelf.Collection.ADDED_7_DAYS, now, zone))
        assertTrue(OnlineSmartShelf.matches(item, OnlineSmartShelf.Collection.UNGROUPED, now, zone))
        assertFalse(OnlineSmartShelf.matches(row("b", group = "Reading"), OnlineSmartShelf.Collection.UNGROUPED, now, zone))
        assertFalse(OnlineSmartShelf.matches(row("c", added = now + 1), OnlineSmartShelf.Collection.ADDED_7_DAYS, now, zone))
    }

    @Test fun collectionAndExistingQueryComposeWithoutChangingOrder() {
        val items = listOf(row("z", group = "Reading"), row("a", group = "Reading"),
            row("b", hasPosition = false, group = "Reading"))
        val smart = OnlineSmartShelf.select(items, OnlineSmartShelf.Collection.CONTINUE, now, zone) { it }
        val filtered = OnlineNovelShelfQuery.select(smart, "", OnlineNovelShelfQuery.Status.ALL,
            OnlineNovelShelfQuery.Sort.TITLE, "Reading") { it }
        assertEquals(listOf("a", "z"), filtered.map { it.entry.title })
    }

    @Test fun emptyShelfHasEveryCollectionWithZeroCount() {
        val snapshot = OnlineSmartShelf.summarize(emptyList(), now, zone)
        assertEquals(today, snapshot.today)
        assertEquals(OnlineSmartShelf.Collection.entries.size, snapshot.counts.size)
        assertTrue(snapshot.counts.values.all { it == 0 })
    }
}
