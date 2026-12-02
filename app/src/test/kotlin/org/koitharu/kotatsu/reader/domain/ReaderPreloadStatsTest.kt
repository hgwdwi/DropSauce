package org.koitharu.kotatsu.reader.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderPreloadStatsTest {

	@Test
	fun tracksBackgroundConcurrencyAndPeak() {
		val stats = ReaderPreloadStats()

		stats.onLoadStarted(isPrefetch = true)
		stats.onLoadStarted(isPrefetch = true)
		stats.onLoadFinished(isPrefetch = true, outcome = ReaderLoadOutcome.COMPLETED)
		stats.onLoadStarted(isPrefetch = true)

		val snapshot = stats.snapshot()
		assertEquals(2, snapshot.activePrefetches)
		assertEquals(2, snapshot.peakActivePrefetches)
		assertEquals(3L, snapshot.startedPrefetches)
		assertEquals(1L, snapshot.completedPrefetches)
	}

	@Test
	fun separatesForegroundAndBackgroundOutcomes() {
		val stats = ReaderPreloadStats()

		stats.onLoadStarted(isPrefetch = false)
		stats.onLoadFinished(isPrefetch = false, outcome = ReaderLoadOutcome.COMPLETED)
		stats.onLoadStarted(isPrefetch = true)
		stats.onLoadFinished(isPrefetch = true, outcome = ReaderLoadOutcome.CANCELLED)
		stats.onLoadStarted(isPrefetch = true)
		stats.onLoadFinished(isPrefetch = true, outcome = ReaderLoadOutcome.FAILED)

		val snapshot = stats.snapshot()
		assertEquals(1L, snapshot.startedForegroundLoads)
		assertEquals(1L, snapshot.completedForegroundLoads)
		assertEquals(0L, snapshot.failedForegroundLoads)
		assertEquals(2L, snapshot.startedPrefetches)
		assertEquals(1L, snapshot.cancelledPrefetches)
		assertEquals(1L, snapshot.failedPrefetches)
		assertEquals(0, snapshot.activePrefetches)
	}

	@Test
	fun countsCacheHitsTaskReuseAndAlreadyLoadedPages() {
		val stats = ReaderPreloadStats()

		stats.onCacheLookup(hit = true)
		stats.onCacheLookup(hit = true)
		stats.onCacheLookup(hit = false)
		stats.onPageLoadRequested()
		stats.onPageLoadRequested()
		stats.onActiveTaskJoined()
		stats.onCompletedTaskReused()
		stats.onAlreadyLoaded()

		val snapshot = stats.snapshot()
		assertEquals(3L, snapshot.cacheLookups)
		assertEquals(2L, snapshot.cacheHits)
		assertEquals(1L, snapshot.cacheMisses)
		assertEquals(2L, snapshot.pageLoadRequests)
		assertEquals(1L, snapshot.activeTaskJoins)
		assertEquals(1L, snapshot.completedTaskReuses)
		assertEquals(1L, snapshot.skippedLoadedPages)
		assertEquals(2f / 3f, snapshot.cacheHitRate, 0.001f)
		assertEquals(0.5f, snapshot.duplicateRequestAvoidanceRate, 0.001f)
	}

	@Test
	fun repeatedFinishesCannotMakeActivePrefetchCountNegative() {
		val stats = ReaderPreloadStats()

		stats.onLoadFinished(isPrefetch = true, outcome = ReaderLoadOutcome.CANCELLED)

		assertEquals(0, stats.snapshot().activePrefetches)
		assertEquals(1L, stats.snapshot().cancelledPrefetches)
	}
}
