package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Test

class MangaReaderCacheTest {
    @Test fun evictsLeastRecentlyUsedByWeight() {
        val cache = MangaReaderCache<Int>(10, 3) { it.toLong() }
        cache.put(0, 4)
        cache.put(1, 4)
        assertEquals(4, cache.get(0))
        cache.put(2, 5)
        assertNull(cache.get(1))
        assertEquals(4, cache.get(0))
        assertEquals(5, cache.get(2))
        assertEquals(9L, cache.bytes)
    }

    @Test fun respectsEntryLimit() {
        val cache = MangaReaderCache<Int>(100, 2) { it.toLong() }
        cache.put(0, 1)
        cache.put(1, 1)
        cache.put(2, 1)
        assertEquals(2, cache.size)
        assertNull(cache.get(0))
    }

    @Test fun replacementsDoNotDoubleCount() {
        val cache = MangaReaderCache<Int>(10, 3) { it.toLong() }
        cache.put(0, 2)
        cache.put(0, 7)
        assertEquals(7L, cache.bytes)
        assertEquals(1, cache.size)
    }

    @Test fun oversizedEntryIsNotRetained() {
        val cache = MangaReaderCache<Int>(10, 3) { it.toLong() }
        cache.put(0, 3)
        cache.put(1, 11)
        assertNull(cache.get(1))
        assertEquals(3L, cache.bytes)
    }

    @Test fun clearReleasesAllCacheReferences() {
        val cache = MangaReaderCache<Int>(10, 3) { it.toLong() }
        cache.put(0, 3)
        cache.clear()
        assertEquals(0L, cache.bytes)
        assertEquals(0, cache.size)
        assertNull(cache.get(0))
    }

    @Test fun trimToBytesEvictsLeastRecentlyUsedEntriesFirst() {
        val cache = MangaReaderCache<Int>(100, 4) { it.toLong() }
        cache.put(0, 4)
        cache.put(1, 5)
        cache.get(0)

        cache.trimToBytes(5)

        assertNull(cache.get(1))
        assertEquals(4, cache.get(0))
        assertEquals(4L, cache.bytes)
        assertEquals(1, cache.size)
    }

    @Test fun trimToZeroDropsAllReferences() {
        val cache = MangaReaderCache<Int>(100, 4) { it.toLong() }
        cache.put(0, 4)
        cache.put(1, 5)

        cache.trimToBytes(0)

        assertEquals(0L, cache.bytes)
        assertEquals(0, cache.size)
    }
}
