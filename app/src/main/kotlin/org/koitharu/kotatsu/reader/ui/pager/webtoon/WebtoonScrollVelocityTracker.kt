package org.koitharu.kotatsu.reader.ui.pager.webtoon

/** Smooths nested-scroll deltas into a signed pixels-per-second estimate. */
internal class WebtoonScrollVelocityTracker(
    private val staleAfterMillis: Long = 250L,
    private val smoothing: Float = 0.45f,
) {

    private var lastMovementAt: Long? = null
    var velocityPixelsPerSecond: Float = 0f
        private set

    fun add(deltaPixels: Int, nowMillis: Long): Float {
        if (deltaPixels == 0) {
            val last = lastMovementAt
            if (last == null || nowMillis - last > staleAfterMillis) {
                velocityPixelsPerSecond = 0f
            }
            return velocityPixelsPerSecond
        }

        val previous = lastMovementAt
        lastMovementAt = nowMillis
        if (previous == null) {
            velocityPixelsPerSecond = 0f
            return velocityPixelsPerSecond
        }

        val elapsed = nowMillis - previous
        if (elapsed <= 0L) {
            velocityPixelsPerSecond = 0f
            return velocityPixelsPerSecond
        }

        val instant = deltaPixels * 1000f / elapsed
        velocityPixelsPerSecond = when {
            elapsed > staleAfterMillis -> instant
            velocityPixelsPerSecond == 0f -> instant
            velocityPixelsPerSecond * instant < 0f -> instant
            else -> velocityPixelsPerSecond * (1f - smoothing) + instant * smoothing
        }
        return velocityPixelsPerSecond
    }

    fun reset() {
        lastMovementAt = null
        velocityPixelsPerSecond = 0f
    }
}
