package org.koitharu.kotatsu.settings.compose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.koitharu.kotatsu.legado.OnlineNovelReaderPreferences

class AppearancePresetTest {
    @Test
    fun eachPresetHasUniqueSchemeAndBoundedSettings() {
        assertEquals(3, AppearancePreset.entries.map { it.scheme }.distinct().size)
        for (preset in AppearancePreset.entries) {
            assertTrue(preset.epubSize in 50..200)
            assertTrue(preset.onlineSize in 12..36)
            assertTrue(preset.lineHeight in 120..220)
            assertTrue(preset.spacing in 0..24)
            assertTrue(preset.margin in 8..40)
            assertEquals(preset.wallpaperOpacity, preset.shelf().wallpaperOpacity)
            assertEquals(preset.cardOpacity, preset.shelf().cardOpacity)
            assertTrue(preset.wallpaperOpacity in 0..15)
            assertTrue(preset.cardOpacity in 85..100)
        }
    }

    @Test
    fun onlinePresetPreservesFontImmersionAlignmentAndLetterSpacing() {
        val previous = OnlineNovelReaderPreferences(
            font = OnlineNovelReaderPreferences.Font.SERIF, immersive = true, justify = true, letterSpacingTenths = 4,
        )
        for (preset in AppearancePreset.entries) {
            val result = preset.online(previous)
            assertEquals(previous.font, result.font)
            assertEquals(previous.immersive, result.immersive)
            assertEquals(previous.justify, result.justify)
            assertEquals(previous.letterSpacingTenths, result.letterSpacingTenths)
            assertEquals(OnlineNovelReaderPreferences.Theme.APP, result.theme)
            assertEquals(preset.onlineSize, result.fontSize)
        }
    }
}
