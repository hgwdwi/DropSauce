package org.koitharu.kotatsu.reader.ui.pager.webtoon

import kotlin.math.roundToInt

/** Avoid integer multiplication overflow before scaling very tall images. */
internal object WebtoonGeometry {
    fun fitHeight(sourceWidth: Int, sourceHeight: Int, viewportWidth: Int): Int {
        if (sourceWidth <= 0 || sourceHeight <= 0 || viewportWidth <= 0) return 0
        return (sourceHeight.toDouble() * viewportWidth / sourceWidth)
            .coerceIn(0.0, Int.MAX_VALUE.toDouble()).roundToInt()
    }

    fun scrollRange(sourceWidth: Int, sourceHeight: Int, width: Int, height: Int): Int {
        if (height <= 0) return 0
        return (fitHeight(sourceWidth, sourceHeight, width) - height).coerceAtLeast(0)
    }

    fun scrollBy(position: Int, delta: Int, range: Int): Int =
        (position.toLong() + delta).coerceIn(0L, range.coerceAtLeast(0).toLong()).toInt()
}
