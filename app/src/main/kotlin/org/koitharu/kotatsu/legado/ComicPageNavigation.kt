package org.koitharu.kotatsu.legado

import kotlin.math.abs

/** Maps a completed horizontal gesture to an adjacent chapter page. */
internal object ComicPageNavigation {
    const val DEFAULT_SWIPE_THRESHOLD_DP = 56

    /**
     * Maps a horizontal swipe using the selected reading direction. Short gestures and
     * chapter-edge gestures return null so a partial drag never changes the selected page.
     */
    fun chapterDelta(
        currentIndex: Int,
        pageCount: Int,
        dragDistancePx: Float,
        thresholdPx: Float,
        rightToLeft: Boolean = false,
    ): Int? {
        require(pageCount > 0) { "A comic chapter must contain at least one page" }
        require(currentIndex in 0 until pageCount) { "Current page is outside the chapter" }
        require(dragDistancePx.isFinite()) { "Gesture distance must be finite" }
        require(thresholdPx.isFinite() && thresholdPx > 0f) {
            "Swipe threshold must be a positive finite value"
        }
        if (abs(dragDistancePx) < thresholdPx) return null

        val advances = (dragDistancePx < 0f) != rightToLeft
        return when {
            advances && currentIndex == pageCount - 1 -> 1
            !advances && currentIndex == 0 -> -1
            else -> null
        }
    }

    fun targetIndex(
        currentIndex: Int,
        pageCount: Int,
        dragDistancePx: Float,
        thresholdPx: Float,
        rightToLeft: Boolean = false,
    ): Int? {
        require(pageCount > 0) { "A comic chapter must contain at least one page" }
        require(currentIndex in 0 until pageCount) { "Current page is outside the chapter" }
        require(dragDistancePx.isFinite()) { "Gesture distance must be finite" }
        require(thresholdPx.isFinite() && thresholdPx > 0f) {
            "Swipe threshold must be a positive finite value"
        }

        if (abs(dragDistancePx) < thresholdPx) return null

        val advances = (dragDistancePx < 0f) != rightToLeft
        val target = currentIndex + if (advances) 1 else -1
        return target.takeIf { it in 0 until pageCount }
    }
}
