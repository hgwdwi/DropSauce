package org.koitharu.kotatsu.legado

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class OnlineNovelReaderPreferencesInstrumentedTest {
    @Test fun preferencesRoundTripAndNormalizeCorruptValues() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "online-settings-test-" + UUID.randomUUID()
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            assertEquals(OnlineNovelReaderPreferences(), OnlineNovelReaderPreferences.load(prefs))
            val selected = OnlineNovelReaderPreferences(24, 180, 12, 32,
                OnlineNovelReaderPreferences.Font.SERIF, OnlineNovelReaderPreferences.Theme.OLED, true, 7, true, automaticTheme = true)
            selected.save(prefs)
            assertEquals(selected, OnlineNovelReaderPreferences.load(prefs))
            prefs.edit().putInt("font_size", 999).putInt("line_percent", 0)
                .putInt("paragraph_spacing", -10).putInt("page_margin", 100)
                .putString("font_family", "invalid").putString("reading_theme", "invalid")
                .putInt("letter_spacing_tenths", 99).putString("justify_text", "invalid")
                .putString("automatic_theme", "invalid").commit()
            val normalized = OnlineNovelReaderPreferences.load(prefs)
            assertEquals(36, normalized.fontSize)
            assertEquals(120, normalized.linePercent)
            assertEquals(0, normalized.spacing)
            assertEquals(40, normalized.margin)
            assertEquals(OnlineNovelReaderPreferences.Font.DEFAULT, normalized.font)
            assertEquals(OnlineNovelReaderPreferences.Theme.APP, normalized.theme)
            assertTrue(normalized.immersive)
            assertEquals(10, normalized.letterSpacingTenths)
            assertFalse(normalized.justify)
            assertFalse(normalized.automaticTheme)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }
}
