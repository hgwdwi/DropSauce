package org.koitharu.kotatsu.legado

import org.junit.Assert.assertEquals
import org.junit.Test

class OnlineReaderWallpaperPreferencesTest {
    @Test
    fun opacityIsBoundedAndLayoutPresetPreservesIt() {
        assertEquals(8, OnlineNovelReaderPreferences().wallpaperPercent)
        assertEquals(0, OnlineNovelReaderPreferences(wallpaperPercent = -10).normalized().wallpaperPercent)
        assertEquals(15, OnlineNovelReaderPreferences(wallpaperPercent = 90).normalized().wallpaperPercent)
        OnlineNovelReaderPreferences.Preset.entries.forEach { preset ->
            assertEquals(11, OnlineNovelReaderPreferences(wallpaperPercent = 11).applyPreset(preset).wallpaperPercent)
        }
    }
}
