package org.koitharu.kotatsu.search.domain

internal enum class SearchOutcome { RESULTS, EMPTY, FAILED, TIMEOUT, CANCELLED }
internal enum class SourceHealthState { UNKNOWN, HEALTHY, DEGRADED, UNRELIABLE }

internal data class SourceHealthSnapshot(
    val requests: Int,
    val successes: Int,
    val timeouts: Int,
    val meanLatencyMs: Long?,
    val consecutiveFailures: Int,
    val lastSuccessEpochMs: Long?,
) {
    val successRate: Double? get() = if (requests == 0) null else successes.toDouble() / requests
    val timeoutRate: Double? get() = if (requests == 0) null else timeouts.toDouble() / requests
    val state: SourceHealthState get() = when {
        requests < 3 -> SourceHealthState.UNKNOWN
        consecutiveFailures >= 3 -> SourceHealthState.UNRELIABLE
        successRate!! < 0.8 || (meanLatencyMs ?: 0) > 8000 -> SourceHealthState.DEGRADED
        else -> SourceHealthState.HEALTHY
    }
}

/** Session-local passive metrics. No requests, persistence, URLs in logs, or automatic disabling. */
internal class SearchSourceHealth(
    private val windowSize: Int = 20,
    private val maxSources: Int = 256,
) {
    init {
        require(windowSize in 3..100)
        require(maxSources in 1..4096)
    }
    private data class Sample(val outcome: SearchOutcome, val durationMs: Long)
    private class History {
        val samples = ArrayDeque<Sample>()
        var lastSuccess: Long? = null
    }
    private val histories = LinkedHashMap<SearchSourceIdentity, History>()

    @Synchronized
    fun record(source: SearchSourceIdentity, outcome: SearchOutcome, durationMs: Long, epochMs: Long) {
        if (outcome == SearchOutcome.CANCELLED) return
        require(durationMs >= 0 && epochMs >= 0)
        val history = histories.remove(source) ?: History()
        histories[source] = history
        while (histories.size > maxSources) histories.remove(histories.keys.first())
        history.samples.addLast(Sample(outcome, durationMs.coerceAtMost(600_000L)))
        while (history.samples.size > windowSize) history.samples.removeFirst()
        if (outcome.isSuccess()) history.lastSuccess = maxOf(history.lastSuccess ?: 0L, epochMs)
    }

    @Synchronized
    fun snapshot(source: SearchSourceIdentity): SourceHealthSnapshot {
        val history = histories[source] ?: return SourceHealthSnapshot(0, 0, 0, null, 0, null)
        val samples = history.samples
        return SourceHealthSnapshot(
            requests = samples.size,
            successes = samples.count { it.outcome.isSuccess() },
            timeouts = samples.count { it.outcome == SearchOutcome.TIMEOUT },
            meanLatencyMs = if (samples.isEmpty()) null else samples.sumOf { it.durationMs } / samples.size,
            consecutiveFailures = samples.asReversed().takeWhile { !it.outcome.isSuccess() }.size,
            lastSuccessEpochMs = history.lastSuccess,
        )
    }

    @Synchronized
    fun clear() = histories.clear()

    private fun SearchOutcome.isSuccess() = this == SearchOutcome.RESULTS || this == SearchOutcome.EMPTY
}
