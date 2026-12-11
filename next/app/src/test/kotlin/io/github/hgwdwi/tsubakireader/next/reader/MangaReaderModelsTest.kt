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

    @Test fun doublePageSpreadsKeepCoverAloneAndBoundOddAndEvenPageCounts() {
        assertEquals(0, spreadCount(0))
        assertEquals(1, spreadCount(1))
        assertEquals(2, spreadCount(3))
        assertEquals(3, spreadCount(4))
        assertEquals(3, spreadCount(5))
        assertEquals(6, spreadCount(10))
        assertEquals(6, spreadCount(11))

        assertEquals(listOf(0), spreadPageIndices(0, 5))
        assertEquals(listOf(1, 2), spreadPageIndices(1, 5))
        assertEquals(listOf(3, 4), spreadPageIndices(2, 5))
        assertEquals(listOf(3), spreadPageIndices(2, 4))
        assertEquals(2, spreadIndexForPage(4, 5))
        assertEquals(3, firstPageIndexForSpread(2, 4))
        assertEquals(listOf(2, 1), visualSpreadPageIndices(1, 3, rightToLeft = true))
        assertEquals(listOf(1, 2), visualSpreadPageIndices(1, 3, rightToLeft = false))
        assertEquals("1 / 5", pageCounterLabel(0, 5, doublePage = true))
        assertEquals("2–3 / 5", pageCounterLabel(1, 5, doublePage = true))
        assertEquals("3 / 4", pageCounterLabel(2, 4, doublePage = true))
        assertEquals("5 / 5", pageCounterLabel(4, 5, doublePage = false))
    }

    @Test fun doublePageModeFlagsDoNotChangeSinglePageModes() {
        assertTrue(MangaReadingMode.DOUBLE_LTR.isDoublePage)
        assertTrue(MangaReadingMode.DOUBLE_RTL.isDoublePage)
        assertTrue(MangaReadingMode.RTL.isRightToLeft)
        assertTrue(MangaReadingMode.DOUBLE_RTL.isRightToLeft)
        assertTrue(!MangaReadingMode.LTR.isDoublePage)
        assertTrue(!MangaReadingMode.DOUBLE_LTR.isRightToLeft)
    }
}
