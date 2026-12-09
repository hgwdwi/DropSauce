package io.github.hgwdwi.tsubakireader.next.reader

import io.github.hgwdwi.tsubakireader.next.source.MangaPageRef
import org.junit.Assert.*
import org.junit.Test

class MangaReaderModelsTest {
    @Test fun cacheKeysAreRevisionAndFieldBound() {
        assertNotEquals(readerKey("source", "v1", "page"), readerKey("source", "v2", "page"))
        assertNotEquals(readerKey("ab", "c"), readerKey("a", "bc"))
        assertEquals(64, readerKey("x").length)
    }
    @Test fun pageResumeAndPrefetchStayInBounds() {
        assertEquals(0, restorePage(-5, 3))
        assertEquals(2, restorePage(10, 3))
        assertEquals(listOf(1, 2), prefetchPositions(0, 3))
        assertEquals(listOf(2), prefetchPositions(1, 3))
        assertTrue(prefetchPositions(2, 3).isEmpty())
    }
    @Test fun pageOrderIsStableAndDuplicatesRejected() {
        val a = MangaPageRef(0, "https://example.org/0")
        val b = MangaPageRef(1, "https://example.org/1")
        assertEquals(listOf(a,b), normalizeReaderPages(listOf(b,a)))
        assertTrue(runCatching { normalizeReaderPages(listOf(a,a)) }.isFailure)
        assertTrue(runCatching { normalizeReaderPages(emptyList()) }.isFailure)
    }
}
