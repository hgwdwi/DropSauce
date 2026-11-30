package org.koitharu.kotatsu.reader.ui.epub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EpubTypographyTest {
    @Test fun letterSpacingIsBoundedAndPublisherStyleTakesPrecedence() {
        assertEquals(0f, EpubTypography.letterSpacingEm(-10, false), 0.0001f)
        assertEquals(0.05f, EpubTypography.letterSpacingEm(5, false), 0.0001f)
        assertEquals(0.1f, EpubTypography.letterSpacingEm(100, false), 0.0001f)
        assertEquals(0f, EpubTypography.letterSpacingEm(10, true), 0.0001f)
    }

    @Test fun allPresetsRespectExistingPreferenceBounds() {
        val presets = EpubTypography.Preset.entries.map { it.typography }
        for (t in presets) {
            assertTrue(t.fontSize in 50..200)
            assertTrue(t.lineHeight in 100..240)
            assertTrue(t.paragraphSpacing in -32..48)
            assertTrue(t.horizontalPadding in 0..64)
            assertTrue(t.letterSpacing in 0..10)
        }
        assertTrue(presets.zipWithNext().all { (a, b) -> a.fontSize < b.fontSize })
    }
}
