package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Test

class OnlineLibraryOverviewTest {
    private fun item(id: String, available: Boolean = true, hasPosition: Boolean = true,
                     updated: Long? = null, added: Long = 1L) =
        OnlineLibraryOverview.Item(OnlineNovelShelfStore.Entry(
            "https://example.com", "0".repeat(64), "https://example.com/$id", id,
            addedAt = added,
        ), available, hasPosition, updated)

    @Test fun emptySummaryHasNoResumeTarget() {
        assertEquals(OnlineLibraryOverview.Summary(0, 0, null), OnlineLibraryOverview.summarize(emptyList()))
    }

    @Test fun excludesUnavailableAndUnreadFromResumeButCountsAll() {
        val latest = item("latest", updated = 20)
        val summary = OnlineLibraryOverview.summarize(listOf(
            item("unavailable", available = false, updated = 100),
            item("unread", hasPosition = false, updated = 200),
            item("older", updated = 10), latest,
        ))
        assertEquals(4, summary.total)
        assertEquals(1, summary.unavailable)
        assertEquals(latest.entry, summary.recent)
    }

    @Test fun legacyCheckpointAndTiesHaveDeterministicOrdering() {
        val a = item("a", added = 3)
        val b = item("b", added = 3)
        val older = item("z", added = 2)
        assertEquals(a.entry, OnlineLibraryOverview.summarize(listOf(b, older, a)).recent)
        assertEquals(a.entry, OnlineLibraryOverview.summarize(listOf(a, older, b)).recent)
    }

    @Test fun recentEntriesAreBoundedAndExcludeUnavailableUnreadAndDuplicates() {
        val items = List(10) { i -> item("book-$i", updated = i.toLong()) }
        val latest = items.last()
        val result = OnlineLibraryOverview.recentEntries(items + latest +
            item("unavailable", available = false, updated = 100) +
            item("unread", hasPosition = false, updated = 200))
        assertEquals(listOf("book-9", "book-8", "book-7", "book-6", "book-5"), result.map { it.title })
        assertEquals(OnlineLibraryOverview.summarize(items).recent, result.first())
        assertTrue(OnlineLibraryOverview.recentEntries(emptyList()).isEmpty())
    }

    @Test fun singlePassResumeMatchesReferenceSortingAtShelfLimit() {
        val rows = List(200) { i ->
            item("book-$i", available = i % 5 != 0, hasPosition = i % 3 != 0,
                updated = if (i % 7 == 0) null else (i % 11).toLong(), added = (i % 4).toLong())
        }
        for (items in listOf(rows, rows.reversed(), rows.shuffled(kotlin.random.Random(41)))) {
            val expected = items.filter { it.available && it.hasPosition }
                .sortedWith(compareByDescending<OnlineLibraryOverview.Item> { it.updatedAt ?: 0L }
                    .thenByDescending { it.entry.addedAt }
                    .thenBy { it.entry.sourceUrl }
                    .thenBy { it.entry.bookUrl }).firstOrNull()?.entry
            assertEquals(OnlineLibraryOverview.Summary(items.size, items.count { !it.available }, expected),
                OnlineLibraryOverview.summarize(items))
        }
    }
}
