package org.koitharu.kotatsu.legado

import android.content.ComponentCallbacks2

/** Memory-cache targets for Android's process-wide memory pressure callbacks. */
internal object ComicMemoryPressurePolicy {
    const val MODERATE_TARGET_BYTES = 8L * 1024 * 1024

    fun targetBytes(level: Int): Long? = when {
        level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> 0L
        level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE -> MODERATE_TARGET_BYTES
        else -> null
    }
}
