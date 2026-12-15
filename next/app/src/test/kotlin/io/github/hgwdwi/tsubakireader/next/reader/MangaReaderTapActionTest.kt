package io.github.hgwdwi.tsubakireader.next.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class MangaReaderTapActionTest {
    private fun tap(x: Float, mode: MangaReadingMode, y: Float = 0.5f,
                    visible: Boolean = false, zoom: Float = 1f, busy: Boolean = false) =
        readerTapAction(x, y, mode, visible, zoom, busy)

    @Test fun sideZonesRespectSingleAndDoublePageDirection() {
        for (mode in listOf(MangaReadingMode.LTR, MangaReadingMode.DOUBLE_LTR)) {
            assertEquals(ReaderTapAction.PREVIOUS, tap(0.1f, mode))
            assertEquals(ReaderTapAction.NEXT, tap(0.9f, mode))
        }
        for (mode in listOf(MangaReadingMode.RTL, MangaReadingMode.DOUBLE_RTL)) {
            assertEquals(ReaderTapAction.NEXT, tap(0.1f, mode))
            assertEquals(ReaderTapAction.PREVIOUS, tap(0.9f, mode))
        }
    }

    @Test fun stripsZoomAndVisibleControlsDoNotInterceptSideTaps() {
        for (mode in MangaReadingMode.entries) {
            assertEquals(ReaderTapAction.NONE, tap(0.1f, mode, visible = true))
            assertEquals(ReaderTapAction.NONE, tap(0.9f, mode, zoom = 2f))
            assertEquals(ReaderTapAction.NONE, tap(0.1f, mode, busy = true))
        }
        for (mode in listOf(MangaReadingMode.VERTICAL, MangaReadingMode.WEBTOON)) {
            assertEquals(ReaderTapAction.NONE, tap(0.1f, mode))
            assertEquals(ReaderTapAction.NONE, tap(0.9f, mode))
        }
    }

    @Test fun centerAndScreenEdgesHaveDistinctBehavior() {
        for (mode in MangaReadingMode.entries) {
            assertEquals(ReaderTapAction.TOGGLE_CONTROLS, tap(0.5f, mode))
            assertEquals(ReaderTapAction.TOGGLE_CONTROLS, tap(0.5f, mode, visible = true))
            assertEquals(ReaderTapAction.NONE, tap(0.5f, mode, busy = true))
            assertEquals(ReaderTapAction.NONE, tap(0.1f, mode, y = 0.02f))
            assertEquals(ReaderTapAction.NONE, tap(0.9f, mode, y = 0.98f))
            assertEquals(ReaderTapAction.NONE, tap(Float.NaN, mode))
            assertEquals(ReaderTapAction.NONE, tap(-0.1f, mode))
        }
    }
}
