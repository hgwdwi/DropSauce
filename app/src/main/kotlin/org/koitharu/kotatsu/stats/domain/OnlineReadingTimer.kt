package org.koitharu.kotatsu.stats.domain

/** Monotonic elapsed time anchored to wall time at the start of each segment. */
internal class OnlineReadingTimer {
    private var wallStart: Long? = null
    private var elapsedStart = 0L

    fun begin(wallMillis: Long, elapsedMillis: Long) {
        wallStart = wallMillis
        elapsedStart = elapsedMillis
    }

    fun finish(wallMillis: Long, elapsedMillis: Long): ReadingInterval? {
        val start = wallStart ?: return null
        wallStart = null
        val duration = elapsedMillis - elapsedStart
        // Discard discontinuous wall clocks and unexpectedly delayed checkpoints.
        if (start < 0 || duration !in 1_000L..90_000L || wallMillis < start) return null
        if (kotlin.math.abs((wallMillis - start) - duration) > 5_000L) return null
        return ReadingInterval(start, duration)
    }
}
