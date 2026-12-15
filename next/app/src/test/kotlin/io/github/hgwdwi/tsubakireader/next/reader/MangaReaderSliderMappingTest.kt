package io.github.hgwdwi.tsubakireader.next.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class MangaReaderSliderMappingTest {
    @Test
    fun singlePageSliderUsesLogicalPageAndClampsBounds() {
        assertEquals(0, logicalPageForSliderIndex(-1, 6, false))
        assertEquals(3, logicalPageForSliderIndex(3, 6, false))
        assertEquals(5, logicalPageForSliderIndex(99, 6, false))
    }

    @Test
    fun doublePageSliderMapsSpreadIndexToFirstLogicalPage() {
        assertEquals(listOf(0, 1, 3, 5), (0..3).map {
            logicalPageForSliderIndex(it, 7, true)
        })
        assertEquals(listOf(0, 1, 3, 5), (0..3).map {
            logicalPageForSliderIndex(it, 6, true)
        })
        assertEquals(0, logicalPageForSliderIndex(-1, 7, true))
        assertEquals(5, logicalPageForSliderIndex(99, 6, true))
        assertEquals(0, logicalPageForSliderIndex(0, 1, true))
    }

    @Test
    fun everySpreadRoundTripsToItsSliderIndexInBothDirections() {
        for (count in 1..20) {
            for (spread in 0 until spreadCount(count)) {
                val page = logicalPageForSliderIndex(spread, count, true)
                assertEquals(spread, spreadIndexForPage(page, count))
                assertEquals(page, spreadPageIndices(spread, count).first())
                assertEquals(spreadPageIndices(spread, count).reversed(),
                    visualSpreadPageIndices(spread, count, true))
            }
        }
    }
}
