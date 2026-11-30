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
}
