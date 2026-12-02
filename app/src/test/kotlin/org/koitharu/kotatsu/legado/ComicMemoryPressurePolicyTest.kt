package org.koitharu.kotatsu.legado

import android.content.ComponentCallbacks2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ComicMemoryPressurePolicyTest {

    @Test
    fun normalAndBackgroundNeutralLevelsDoNotTrimTheReaderCache() {
        assertNull(ComicMemoryPressurePolicy.targetBytes(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND - 1))
        assertNull(ComicMemoryPressurePolicy.targetBytes(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE - 1))
    }

    @Test
    fun moderateRunningPressureKeepsAtMostEightMiB() {
        assertEquals(
            ComicMemoryPressurePolicy.MODERATE_TARGET_BYTES,
            ComicMemoryPressurePolicy.targetBytes(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE),
        )
    }

    @Test
    fun lowAndCriticalPressureClearAllCachedReferences() {
        assertEquals(0L, ComicMemoryPressurePolicy.targetBytes(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW))
        assertEquals(0L, ComicMemoryPressurePolicy.targetBytes(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL))
        assertEquals(0L, ComicMemoryPressurePolicy.targetBytes(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN))
    }
}
