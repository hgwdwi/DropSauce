package org.koitharu.kotatsu.reader.ui.pager.webtoon

import android.content.ComponentCallbacks2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebtoonMemoryPolicyTest {

    @Test
    fun normalDevicesKeepTheExistingNeighbourWindowAndCache() {
        assertEquals(1_000, WebtoonMemoryPolicy.extraLayoutSpace(1_000, false, false))
        assertEquals(4, WebtoonMemoryPolicy.cachedViewCount(false, false))
    }

    @Test
    fun lowRamDevicesUseHalfTheNeighbourWindowAndOneCachedHolder() {
        assertEquals(500, WebtoonMemoryPolicy.extraLayoutSpace(1_000, true, false))
        assertEquals(1, WebtoonMemoryPolicy.cachedViewCount(true, false))
    }

    @Test
    fun memoryPressureDisablesExtraLayoutAndHolderCache() {
        assertEquals(0, WebtoonMemoryPolicy.extraLayoutSpace(1_000, false, true))
        assertEquals(0, WebtoonMemoryPolicy.extraLayoutSpace(1_000, true, true))
        assertEquals(0, WebtoonMemoryPolicy.cachedViewCount(false, true))
        assertEquals(0, WebtoonMemoryPolicy.cachedViewCount(true, true))
    }

    @Test
    fun invalidViewportHeightsNeverProduceNegativeLayoutSpace() {
        assertEquals(0, WebtoonMemoryPolicy.extraLayoutSpace(0, false, false))
        assertEquals(0, WebtoonMemoryPolicy.extraLayoutSpace(-100, true, false))
    }

    @Test
    fun memoryPressureStartsAtRunningLow() {
        assertFalse(WebtoonMemoryPolicy.isMemoryConstrained(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE))
        assertTrue(WebtoonMemoryPolicy.isMemoryConstrained(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW))
        assertTrue(WebtoonMemoryPolicy.isMemoryConstrained(ComponentCallbacks2.TRIM_MEMORY_COMPLETE))
    }
}
