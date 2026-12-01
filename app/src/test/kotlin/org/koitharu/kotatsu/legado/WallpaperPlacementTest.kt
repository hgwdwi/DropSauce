package org.koitharu.kotatsu.legado

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperPlacementTest {
    @Test
    fun defaultCenterCropMatchesPreviousBehavior() {
        assertEquals(WallpaperRect(-50f, 0f, 200f, 100f), WallpaperPlacement().destination(400, 200, 100f, 100f))
        assertEquals(WallpaperRect(0f, -50f, 100f, 200f), WallpaperPlacement().destination(200, 400, 100f, 100f))
    }

    @Test
    fun anchorsAndZoomKeepViewportCovered() {
        for (w in listOf(64f, 1080f)) for (h in listOf(100f, 2400f)) {
            for ((sw, sh) in listOf(400 to 200, 200 to 400, 512 to 512)) {
                for (zoom in listOf(100, 150, 200)) for (x in listOf(0, 50, 100)) for (y in listOf(0, 50, 100)) {
                    val rect = WallpaperPlacement(zoom, x, y).destination(sw, sh, w, h)
                    assertTrue(rect.left <= 0.001f && rect.top <= 0.001f)
                    assertTrue(rect.left + rect.width >= w - 0.001f)
                    assertTrue(rect.top + rect.height >= h - 0.001f)
                }
            }
        }
    }

    @Test
    fun normalizationAndEdges() {
        assertEquals(WallpaperPlacement(100, 0, 100), WallpaperPlacement(0, -1, 101).normalized())
        assertEquals(WallpaperRect(-300f, -100f, 400f, 200f),
            WallpaperPlacement(200, 100, 100).destination(400, 200, 100f, 100f))
    }
}
