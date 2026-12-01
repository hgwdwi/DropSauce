package org.koitharu.kotatsu.download.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadProgressScaleTest {
    @Test fun variablePagesDoNotReverseProgress() {
        val end = DownloadProgressScale.value(3, 0, 100, 100)
        val next = DownloadProgressScale.value(3, 1, 2, 1)
        assertTrue(next >= end)
        assertEquals(5000, next)
    }

    @Test fun invalidAndExtremeInputsRemainBounded() {
        assertEquals(0, DownloadProgressScale.value(0, 1, 1, 1))
        assertEquals(0, DownloadProgressScale.value(2, -1, 0, -1))
        assertEquals(10000, DownloadProgressScale.value(Int.MAX_VALUE, Int.MAX_VALUE, Int.MAX_VALUE, Int.MAX_VALUE))
    }

    @Test fun chapterBoundaryIsStable() {
        assertEquals(DownloadProgressScale.value(4, 1, 15, 15), DownloadProgressScale.value(4, 2, 100, 0))
        assertEquals(10000, DownloadProgressScale.value(4, 3, 100, 100))
    }
}
