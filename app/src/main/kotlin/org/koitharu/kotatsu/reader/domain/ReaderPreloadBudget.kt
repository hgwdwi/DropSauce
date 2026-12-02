package org.koitharu.kotatsu.reader.domain

/** Direction through the chapter's page indices, as reported by the Webtoon scroller. */
enum class ReaderScrollDirection {
    BACKWARD,
    IDLE,
    FORWARD;

    companion object {
        fun fromVelocity(screensPerSecond: Float): ReaderScrollDirection = when {
            screensPerSecond >= 0.25f -> FORWARD
            screensPerSecond <= -0.25f -> BACKWARD
            else -> IDLE
        }
    }
}

/** Network conditions relevant to background page downloads. */
internal enum class ReaderPreloadNetwork {
    OFFLINE,
    RESTRICTED,
    METERED,
    UNMETERED,
}

/** Bounds scheduled background batches; visible loads remain independent. */
internal data class ReaderPreloadBudget(
    val pagesAhead: Int,
    val forwardStart: Int,
    val backwardStart: Int,
    val maxChunk: Int,
    val pagesBehind: Int = 1,
    val allowFullChapterPrefetch: Boolean = true,
    val allowNextChapterPrefetch: Boolean = true,
    /** Maximum simultaneous background page fetches; visible page loads do not use this limit. */
    val maxConcurrentPrefetches: Int = 2,
) {
    /**
     * Expands only the active travel direction. Network/Data Saver restrictions remain authoritative.
     * Speed is measured in viewport-heights per second, so thresholds are density independent.
     */
    fun withScrollMotion(
        direction: ReaderScrollDirection,
        screensPerSecond: Float,
    ): ReaderPreloadBudget {
        if (direction == ReaderScrollDirection.IDLE || !allowFullChapterPrefetch || pagesAhead == 0) {
            return this
        }
        val speed = screensPerSecond.coerceAtLeast(0f)
        val extraPages = when {
            speed >= 2.5f -> 4
            speed >= 1.2f -> 2
            else -> 0
        }
        if (extraPages == 0) return this
        val maxAhead = if (maxChunk <= 2) 4 else 8
        return copy(
            pagesAhead = (pagesAhead + extraPages).coerceAtMost(maxAhead),
            pagesBehind = if (speed >= 1.8f) 0 else pagesBehind.coerceAtMost(1),
        )
    }

    companion object {
        fun forMode(
            webtoon: Boolean,
            lowRam: Boolean,
            network: ReaderPreloadNetwork = ReaderPreloadNetwork.UNMETERED,
        ): ReaderPreloadBudget = when (network) {
            ReaderPreloadNetwork.OFFLINE ->
                ReaderPreloadBudget(
                    0, 1, 1, 1,
                    pagesBehind = 0,
                    allowFullChapterPrefetch = false,
                    allowNextChapterPrefetch = false,
                    maxConcurrentPrefetches = 1,
                )

            ReaderPreloadNetwork.RESTRICTED ->
                ReaderPreloadBudget(
                    1, 1, 1, 1,
                    pagesBehind = 0,
                    allowFullChapterPrefetch = false,
                    allowNextChapterPrefetch = false,
                    maxConcurrentPrefetches = 1,
                )

            ReaderPreloadNetwork.METERED -> when {
                webtoon && lowRam -> ReaderPreloadBudget(2, 1, 1, 1, maxConcurrentPrefetches = 1)
                webtoon -> ReaderPreloadBudget(2, 1, 1, 2, maxConcurrentPrefetches = 1)
                else -> ReaderPreloadBudget(3, 2, 2, 3, maxConcurrentPrefetches = 1)
            }

            ReaderPreloadNetwork.UNMETERED -> when {
                webtoon && lowRam -> ReaderPreloadBudget(2, 1, 1, 2, maxConcurrentPrefetches = 1)
                webtoon -> ReaderPreloadBudget(4, 2, 2, 3)
                else -> ReaderPreloadBudget(4, 3, 4, 5)
            }
        }
    }
}
