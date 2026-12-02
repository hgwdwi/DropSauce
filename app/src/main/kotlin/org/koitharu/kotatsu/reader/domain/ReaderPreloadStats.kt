package org.koitharu.kotatsu.reader.domain

/** Terminal result used by the reader's lightweight page-loading diagnostics. */
internal enum class ReaderLoadOutcome {
	COMPLETED,
	FAILED,
	CANCELLED,
}

internal data class ReaderPreloadStatsSnapshot(
	val activePrefetches: Int,
	val peakActivePrefetches: Int,
	val startedPrefetches: Long,
	val completedPrefetches: Long,
	val failedPrefetches: Long,
	val cancelledPrefetches: Long,
	val startedForegroundLoads: Long,
	val completedForegroundLoads: Long,
	val failedForegroundLoads: Long,
	val cancelledForegroundLoads: Long,
	val pageLoadRequests: Long,
	val activeTaskJoins: Long,
	val completedTaskReuses: Long,
	val cacheLookups: Long,
	val cacheHits: Long,
	val cacheMisses: Long,
	val skippedLoadedPages: Long,
) {
	val cacheHitRate: Float
		get() = if (cacheLookups == 0L) 0f else cacheHits.toFloat() / cacheLookups

	/** Fraction of page requests that joined an already active load instead of starting another. */
	val duplicateRequestAvoidanceRate: Float
		get() = if (pageLoadRequests == 0L) 0f else activeTaskJoins.toFloat() / pageLoadRequests
}

/**
 * Thread-safe counters for distinguishing visible work from speculative downloads.
 * Counters are process-local diagnostics; they never affect scheduling decisions.
 */
internal class ReaderPreloadStats {

	private var activePrefetches = 0
	private var peakActivePrefetches = 0
	private var startedPrefetches = 0L
	private var completedPrefetches = 0L
	private var failedPrefetches = 0L
	private var cancelledPrefetches = 0L
	private var startedForegroundLoads = 0L
	private var completedForegroundLoads = 0L
	private var failedForegroundLoads = 0L
	private var cancelledForegroundLoads = 0L
	private var pageLoadRequests = 0L
	private var activeTaskJoins = 0L
	private var completedTaskReuses = 0L
	private var cacheLookups = 0L
	private var cacheHits = 0L
	private var cacheMisses = 0L
	private var skippedLoadedPages = 0L

	@Synchronized
	fun onLoadStarted(isPrefetch: Boolean) {
		if (isPrefetch) {
			startedPrefetches++
			activePrefetches++
			peakActivePrefetches = maxOf(peakActivePrefetches, activePrefetches)
		} else {
			startedForegroundLoads++
		}
	}

	@Synchronized
	fun onLoadFinished(isPrefetch: Boolean, outcome: ReaderLoadOutcome) {
		if (isPrefetch) {
			activePrefetches = (activePrefetches - 1).coerceAtLeast(0)
			when (outcome) {
				ReaderLoadOutcome.COMPLETED -> completedPrefetches++
				ReaderLoadOutcome.FAILED -> failedPrefetches++
				ReaderLoadOutcome.CANCELLED -> cancelledPrefetches++
			}
		} else {
			when (outcome) {
				ReaderLoadOutcome.COMPLETED -> completedForegroundLoads++
				ReaderLoadOutcome.FAILED -> failedForegroundLoads++
				ReaderLoadOutcome.CANCELLED -> cancelledForegroundLoads++
			}
		}
	}

	@Synchronized
	fun onPageLoadRequested() {
		pageLoadRequests++
	}

	@Synchronized
	fun onActiveTaskJoined() {
		activeTaskJoins++
	}

	@Synchronized
	fun onCompletedTaskReused() {
		completedTaskReuses++
	}

	@Synchronized
	fun onCacheLookup(hit: Boolean) {
		cacheLookups++
		if (hit) {
			cacheHits++
		} else {
			cacheMisses++
		}
	}

	@Synchronized
	fun onAlreadyLoaded() {
		skippedLoadedPages++
	}

	@Synchronized
	fun snapshot() = ReaderPreloadStatsSnapshot(
		activePrefetches = activePrefetches,
		peakActivePrefetches = peakActivePrefetches,
		startedPrefetches = startedPrefetches,
		completedPrefetches = completedPrefetches,
		failedPrefetches = failedPrefetches,
		cancelledPrefetches = cancelledPrefetches,
		startedForegroundLoads = startedForegroundLoads,
		completedForegroundLoads = completedForegroundLoads,
		failedForegroundLoads = failedForegroundLoads,
		cancelledForegroundLoads = cancelledForegroundLoads,
		pageLoadRequests = pageLoadRequests,
		activeTaskJoins = activeTaskJoins,
		completedTaskReuses = completedTaskReuses,
		cacheLookups = cacheLookups,
		cacheHits = cacheHits,
		cacheMisses = cacheMisses,
		skippedLoadedPages = skippedLoadedPages,
	)
}
