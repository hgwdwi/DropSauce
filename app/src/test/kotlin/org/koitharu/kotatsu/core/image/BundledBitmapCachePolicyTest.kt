package org.koitharu.kotatsu.core.image

import android.content.ComponentCallbacks2
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BundledBitmapCachePolicyTest {

    @Test
    fun onlySmallPositiveBitmapsAreEligibleForTheReuseStash() {
        assertFalse(BundledBitmapCachePolicy.shouldCache(0L))
        assertTrue(BundledBitmapCachePolicy.shouldCache(1L))
        assertTrue(BundledBitmapCachePolicy.shouldCache(BundledBitmapCachePolicy.MAX_CACHED_BYTES))
        assertFalse(BundledBitmapCachePolicy.shouldCache(BundledBitmapCachePolicy.MAX_CACHED_BYTES + 1L))
    }

    @Test
    fun runningLowAndHigherMemoryLevelsClearReusableBitmaps() {
        assertFalse(BundledBitmapCachePolicy.shouldClear(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE))
        assertTrue(BundledBitmapCachePolicy.shouldClear(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW))
        assertTrue(BundledBitmapCachePolicy.shouldClear(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL))
        assertTrue(BundledBitmapCachePolicy.shouldClear(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN))
        assertTrue(BundledBitmapCachePolicy.shouldClear(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND))
        assertTrue(BundledBitmapCachePolicy.shouldClear(ComponentCallbacks2.TRIM_MEMORY_COMPLETE))
    }

    @Test
    fun onlyForegroundPressurePausesBitmapReuse() {
        assertFalse(BundledBitmapCachePolicy.shouldPauseCaching(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE))
        assertTrue(BundledBitmapCachePolicy.shouldPauseCaching(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW))
        assertTrue(BundledBitmapCachePolicy.shouldPauseCaching(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL))
        assertFalse(BundledBitmapCachePolicy.shouldPauseCaching(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN))
        assertFalse(BundledBitmapCachePolicy.shouldPauseCaching(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND))
    }
}
