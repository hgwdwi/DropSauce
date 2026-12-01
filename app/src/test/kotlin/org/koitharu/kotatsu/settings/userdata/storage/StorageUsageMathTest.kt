package org.koitharu.kotatsu.settings.userdata.storage

import org.junit.Assert.assertEquals
import org.junit.Test

class StorageUsageMathTest {
    @Test fun cacheBreakdownDoesNotDoubleCount() {
        assertEquals(40L, StorageUsageMath.remainingCache(100, 30, 30))
        assertEquals(0L, StorageUsageMath.remainingCache(20, 30, 30))
        assertEquals(0L, StorageUsageMath.remainingCache(0, Long.MAX_VALUE, Long.MAX_VALUE))
    }
    @Test fun invalidTotalsAndFractionsStayBounded() {
        assertEquals(0f, StorageUsageMath.fraction(0, 0.0), 0f)
        assertEquals(0f, StorageUsageMath.fraction(1, Double.NaN), 0f)
        assertEquals(1f, StorageUsageMath.fraction(100, 50.0), 0f)
        assertEquals(0.25f, StorageUsageMath.fraction(25, 100.0), 0f)
    }
}
