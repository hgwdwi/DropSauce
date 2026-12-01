package org.koitharu.kotatsu.reader.ui.pager.webtoon

import org.junit.Assert.*
import org.junit.Test

class WebtoonGeometryTest {
    @Test fun longImageDoesNotOverflowBeforeDivision() {
        assertEquals(3_000_000, WebtoonGeometry.fitHeight(1000, 3_000_000, 1000))
        assertEquals(2_999_000, WebtoonGeometry.scrollRange(1000, 3_000_000, 1000, 1000))
    }
    @Test fun scrollClampsWithoutOverflow() {
        assertEquals(Int.MAX_VALUE, WebtoonGeometry.scrollBy(Int.MAX_VALUE - 10, 100, Int.MAX_VALUE))
        assertEquals(0, WebtoonGeometry.scrollBy(5, Int.MIN_VALUE, 100))
        assertEquals(100, WebtoonGeometry.scrollBy(90, 20, 100))
    }
    @Test fun emptyScrollRangeAlwaysResetsOffsetToZero() {
        assertEquals(0, WebtoonGeometry.scrollBy(1234, 50, 0))
    }

    @Test fun ordinaryAndUnmeasuredImagesRemainSafe() {
        assertEquals(1500, WebtoonGeometry.fitHeight(800, 1200, 1000))
        assertEquals(0, WebtoonGeometry.scrollRange(800, 500, 1000, 1000))
        assertEquals(0, WebtoonGeometry.scrollRange(0, 1000, 1000, 1000))
        assertEquals(0, WebtoonGeometry.scrollRange(800, 1000, 1000, 0))
    }
}
