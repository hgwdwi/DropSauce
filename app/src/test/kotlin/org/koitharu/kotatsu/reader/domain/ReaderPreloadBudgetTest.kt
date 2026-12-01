package org.koitharu.kotatsu.reader.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderPreloadBudgetTest {

    @Test
    fun normalPagedReaderRetainsExistingBatchSizes() {
        assertEquals(
            ReaderPreloadBudget(4, 3, 4, 5),
            ReaderPreloadBudget.forMode(false, false),
        )
    }

    @Test
    fun webtoonUsesSmallerBackgroundBatches() {
        assertEquals(
            ReaderPreloadBudget(4, 2, 2, 3),
            ReaderPreloadBudget.forMode(true, false),
        )
        assertEquals(
            ReaderPreloadBudget(2, 1, 1, 2),
            ReaderPreloadBudget.forMode(true, true),
        )
    }

    @Test
    fun meteredNetworkReducesWebtoonPrefetchWindowAndChunkSize() {
        assertEquals(
            ReaderPreloadBudget(2, 1, 1, 2),
            ReaderPreloadBudget.forMode(true, false, ReaderPreloadNetwork.METERED),
        )
        assertEquals(
            ReaderPreloadBudget(2, 1, 1, 1),
            ReaderPreloadBudget.forMode(true, true, ReaderPreloadNetwork.METERED),
        )
    }

    @Test
    fun restrictedNetworkKeepsOnlyNearbyPagesAndDisablesChapterPrefetch() {
        val budget = ReaderPreloadBudget.forMode(true, false, ReaderPreloadNetwork.RESTRICTED)

        assertEquals(0, budget.pagesBehind)
        assertEquals(1, budget.pagesAhead)
        assertEquals(1, budget.maxChunk)
        assertFalse(budget.allowFullChapterPrefetch)
        assertFalse(budget.allowNextChapterPrefetch)
    }

    @Test
    fun offlineNetworkDoesNotScheduleAdjacentOrNextChapterPrefetch() {
        val budget = ReaderPreloadBudget.forMode(true, false, ReaderPreloadNetwork.OFFLINE)

        assertEquals(0, budget.pagesBehind)
        assertEquals(0, budget.pagesAhead)
        assertFalse(budget.allowFullChapterPrefetch)
        assertFalse(budget.allowNextChapterPrefetch)
    }

    @Test
    fun meteredStandardReaderUsesSmallerChunksWithoutChangingUnmeteredDefaults() {
        assertEquals(
            ReaderPreloadBudget(3, 2, 2, 3),
            ReaderPreloadBudget.forMode(false, false, ReaderPreloadNetwork.METERED),
        )
        assertTrue(
            ReaderPreloadBudget.forMode(false, false, ReaderPreloadNetwork.METERED)
                .allowFullChapterPrefetch,
        )
    }
}
