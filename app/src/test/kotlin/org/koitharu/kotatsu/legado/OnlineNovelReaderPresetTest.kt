package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Test

class OnlineNovelReaderPresetTest {
    @Test fun presetsChangeLayoutWithoutChangingThemeFontOrImmersive() {
        val original = OnlineNovelReaderPreferences(theme = OnlineNovelReaderPreferences.Theme.GREEN,
            font = OnlineNovelReaderPreferences.Font.SERIF, immersive = true, justify = true, automaticTheme = true)
        val compact = original.applyPreset(OnlineNovelReaderPreferences.Preset.COMPACT)
        val balanced = original.applyPreset(OnlineNovelReaderPreferences.Preset.BALANCED)
        val large = original.applyPreset(OnlineNovelReaderPreferences.Preset.LARGE)
        assertEquals(listOf(16, 18, 24), listOf(compact.fontSize, balanced.fontSize, large.fontSize))
        for (value in listOf(compact, balanced, large)) {
            assertEquals(original.theme, value.theme)
            assertEquals(original.font, value.font)
            assertTrue(value.immersive)
            assertTrue(value.automaticTheme)
            assertFalse(value.justify)
            assertEquals(value, value.normalized())
        }
    }

    @Test fun automaticThemeUsesLocalDayNightAndPreservesManualChoice() {
        val manual = OnlineNovelReaderPreferences(theme = OnlineNovelReaderPreferences.Theme.GREEN)
        val automatic = manual.copy(automaticTheme = true)
        for (hour in 0..23) {
            assertEquals(manual.theme, manual.effectiveTheme(hour))
            assertEquals(if (hour in 7 until 19) OnlineNovelReaderPreferences.Theme.PAPER
                else OnlineNovelReaderPreferences.Theme.DARK, automatic.effectiveTheme(hour))
        }
        assertEquals(manual.theme, automatic.effectiveTheme(-1))
        assertEquals(manual.theme, automatic.effectiveTheme(24))
        assertEquals(manual.theme, automatic.copy(automaticTheme = false).effectiveTheme(12))
    }

    @Test fun letterSpacingIsBounded() {
        assertEquals(0, OnlineNovelReaderPreferences(letterSpacingTenths = -1).normalized().letterSpacingTenths)
        assertEquals(10, OnlineNovelReaderPreferences(letterSpacingTenths = 999).normalized().letterSpacingTenths)
    }
}
