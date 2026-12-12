package io.github.hgwdwi.tsubakireader.next.data

import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryGridLayoutTest {
    @Test
    fun phoneUsesTwoColumnsLikeMihonReference() {
        assertEquals(2, mihonGridColumnCount(393))
    }

    @Test
    fun tabletGridExpandsWithAvailableWidth() {
        assertEquals(3, mihonGridColumnCount(640))
        assertEquals(4, mihonGridColumnCount(800))
        assertEquals(5, mihonGridColumnCount(1000))
    }
}
