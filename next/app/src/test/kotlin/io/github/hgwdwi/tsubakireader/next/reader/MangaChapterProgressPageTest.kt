package io.github.hgwdwi.tsubakireader.next.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class MangaChapterProgressPageTest {
    @Test
    fun finalSpreadReportsLastPageForOddAndEvenCounts() {
        assertEquals(6, chapterProgressPage(5, 7, true))
        assertEquals(5, chapterProgressPage(5, 6, true))
        assertEquals(2, chapterProgressPage(1, 3, true))
        assertEquals(1, chapterProgressPage(1, 2, true))
        assertEquals(0, chapterProgressPage(0, 1, true))
    }

    @Test
    fun earlierSpreadsAndSinglePageModesRetainResumeSemantics() {
        assertEquals(0, chapterProgressPage(0, 7, true))
        assertEquals(1, chapterProgressPage(1, 7, true))
        assertEquals(3, chapterProgressPage(4, 7, true))
        assertEquals(5, chapterProgressPage(5, 7, false))
        assertEquals(0, chapterProgressPage(-1, 7, false))
    }

    @Test
    fun finalProgressAlwaysRestoresToSameSpread() {
        for (count in 1..100) {
            for (spread in 0 until spreadCount(count)) {
                val anchor = firstPageIndexForSpread(spread, count)
                val report = chapterProgressPage(anchor, count, true)
                assertEquals(spread, spreadIndexForPage(report, count))
                assertEquals(spread == spreadCount(count) - 1, report == count - 1)
            }
        }
    }
}
