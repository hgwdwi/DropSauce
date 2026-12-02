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
            ReaderPreloadBudget(2, 1, 1, 2, maxConcurrentPrefetches = 1),
            ReaderPreloadBudget.forMode(true, true),
        )
    }

    @Test
    fun meteredNetworkReducesWebtoonPrefetchWindowAndChunkSize() {
        assertEquals(
            ReaderPreloadBudget(2, 1, 1, 2, maxConcurrentPrefetches = 1),
            ReaderPreloadBudget.forMode(true, false, ReaderPreloadNetwork.METERED),
        )
        assertEquals(
            ReaderPreloadBudget(2, 1, 1, 1, maxConcurrentPrefetches = 1),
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
        assertEquals(1, budget.maxConcurrentPrefetches)
    }

    @Test
    fun offlineNetworkDoesNotScheduleAdjacentOrNextChapterPrefetch() {
        val budget = ReaderPreloadBudget.forMode(true, false, ReaderPreloadNetwork.OFFLINE)

        assertEquals(0, budget.pagesBehind)
        assertEquals(0, budget.pagesAhead)
        assertFalse(budget.allowFullChapterPrefetch)
        assertFalse(budget.allowNextChapterPrefetch)
        assertEquals(1, budget.maxConcurrentPrefetches)
    }

    @Test
    fun scrollDirectionUsesSignedVelocityWithAnIdleDeadZone() {
        assertEquals(ReaderScrollDirection.FORWARD, ReaderScrollDirection.fromVelocity(0.5f))
        assertEquals(ReaderScrollDirection.BACKWARD, ReaderScrollDirection.fromVelocity(-0.5f))
        assertEquals(ReaderScrollDirection.IDLE, ReaderScrollDirection.fromVelocity(0.1f))
        assertEquals(ReaderScrollDirection.IDLE, ReaderScrollDirection.fromVelocity(-0.1f))
    }

    @Test
    fun fastMotionExpandsOnlyTheTravelWindow() {
        val base = ReaderPreloadBudget.forMode(true, false)
        val fastForward = base.withScrollMotion(ReaderScrollDirection.FORWARD, 2.0f)
        val fastBackward = base.withScrollMotion(ReaderScrollDirection.BACKWARD, 2.0f)

        assertEquals(6, fastForward.pagesAhead)
        assertEquals(0, fastForward.pagesBehind)
        assertEquals(fastForward, fastBackward)
        assertEquals(base, base.withScrollMotion(ReaderScrollDirection.IDLE, 3.0f))
    }

    @Test
    fun veryFastMotionIsCappedForLowRamAndMeteredProfiles() {
        val lowRam = ReaderPreloadBudget.forMode(true, true)
            .withScrollMotion(ReaderScrollDirection.FORWARD, 3.0f)
        val metered = ReaderPreloadBudget.forMode(true, false, ReaderPreloadNetwork.METERED)
            .withScrollMotion(ReaderScrollDirection.FORWARD, 3.0f)

        assertEquals(4, lowRam.pagesAhead)
        assertEquals(4, metered.pagesAhead)
    }

    @Test
    fun motionNeverOverridesRestrictedOrOfflineNetworkBudgets() {
        for (network in listOf(ReaderPreloadNetwork.RESTRICTED, ReaderPreloadNetwork.OFFLINE)) {
            val base = ReaderPreloadBudget.forMode(true, false, network)
            assertEquals(base, base.withScrollMotion(ReaderScrollDirection.FORWARD, 4.0f))
            assertFalse(base.withScrollMotion(ReaderScrollDirection.FORWARD, 4.0f).allowFullChapterPrefetch)
        }
    }

    @Test
    fun meteredStandardReaderUsesSmallerChunksWithoutChangingUnmeteredDefaults() {
        assertEquals(
            ReaderPreloadBudget(3, 2, 2, 3, maxConcurrentPrefetches = 1),
            ReaderPreloadBudget.forMode(false, false, ReaderPreloadNetwork.METERED),
        )
        assertTrue(
            ReaderPreloadBudget.forMode(false, false, ReaderPreloadNetwork.METERED)
                .allowFullChapterPrefetch,
        )
        assertEquals(
            2,
            ReaderPreloadBudget.forMode(false, false).maxConcurrentPrefetches,
        )
        assertEquals(
            1,
            ReaderPreloadBudget.forMode(false, false, ReaderPreloadNetwork.METERED).maxConcurrentPrefetches,
        )
    }
}
