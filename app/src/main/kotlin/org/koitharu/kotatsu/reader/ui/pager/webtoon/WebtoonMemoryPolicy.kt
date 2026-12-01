package org.koitharu.kotatsu.reader.ui.pager.webtoon

import android.content.ComponentCallbacks2

/** Keeps Webtoon neighbour retention proportional to the device's available memory. */
internal object WebtoonMemoryPolicy {

    fun isMemoryConstrained(level: Int): Boolean =
        level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW

    fun cachedViewCount(isLowRam: Boolean, isMemoryConstrained: Boolean): Int = when {
        isMemoryConstrained -> 0
        isLowRam -> 1
        else -> 4
    }

    fun extraLayoutSpace(
        viewportHeight: Int,
        isLowRam: Boolean,
        isMemoryConstrained: Boolean,
    ): Int = when {
        viewportHeight <= 0 || isMemoryConstrained -> 0
        isLowRam -> viewportHeight / 2
        else -> viewportHeight
    }
}
