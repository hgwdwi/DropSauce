package org.koitharu.kotatsu.legado

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperEffectsTest {
    @Test
    fun defaultPreservesExistingOpacityAndZeroHidesWallpaper() {
        assertEquals(0.08f, WallpaperPlacement().effectiveOpacity(8, false), 0.0001f)
        assertEquals(0f, WallpaperPlacement(enhanced = true).effectiveOpacity(0, true), 0f)
    }

    @Test
    fun onlyShelvesMayExceedReaderLimit() {
        for (percent in -5..25) for (veil in -10..100) {
            val p = WallpaperPlacement(veil = veil, enhanced = true)
            assertTrue(p.effectiveOpacity(percent, false) in 0f..0.15f)
            assertTrue(p.effectiveOpacity(percent, true) in 0f..0.30f)
        }
        assertEquals(0.30f, WallpaperPlacement(enhanced = true).effectiveOpacity(15, true), 0.0001f)
    }

    @Test
    fun veilAttenuatesAndResetCanPreserveCrop() {
        val p = WallpaperPlacement(180, 10, 90, WallpaperEffect.MONOCHROME, 60, true)
        assertEquals(0.12f, p.effectiveOpacity(15, true), 0.0001f)
        assertEquals(80, p.copy(veil = 95).normalized().veil)
        val reset = p.copy(effect = WallpaperEffect.ORIGINAL, veil = 0, enhanced = false)
        assertEquals(WallpaperPlacement(180, 10, 90), reset)
        assertEquals(0f, WallpaperEffect.MONOCHROME.saturation, 0f)
    }
}
