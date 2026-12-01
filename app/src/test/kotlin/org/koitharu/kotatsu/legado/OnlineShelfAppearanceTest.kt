package org.koitharu.kotatsu.legado

import org.junit.Assert.assertEquals
import org.junit.Test

class OnlineShelfAppearanceTest {
    @Test
    fun normalizedBounds() {
        assertEquals(OnlineShelfAppearance(0, 100), OnlineShelfAppearance(-20, 200).normalized())
        assertEquals(OnlineShelfAppearance(15, 85), OnlineShelfAppearance(50, 0).normalized())
    }

    @Test
    fun noVisibleWallpaperPreservesOpaqueCardSurface() {
        assertEquals(1f, OnlineShelfAppearance(10, 85).effectiveCardAlpha(false), 0f)
        assertEquals(1f, OnlineShelfAppearance(0, 85).effectiveCardAlpha(true), 0f)
    }

    @Test
    fun alphaChangesOnlyWithinAllowedRange() {
        assertEquals(0.9f, OnlineShelfAppearance().effectiveCardAlpha(true), 0.001f)
        assertEquals(0.85f, OnlineShelfAppearance(15, 0).effectiveCardAlpha(true), 0.001f)
        assertEquals(1f, OnlineShelfAppearance(15, 120).effectiveCardAlpha(true), 0f)
    }
}
