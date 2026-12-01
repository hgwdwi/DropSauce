package org.koitharu.kotatsu.core.prefs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomHueTest {
    @Test
    fun coversEveryFifteenDegreeAnchor() {
        val hues = ColorScheme.entries.mapNotNull { it.customHue }
        assertEquals((0 until 360 step 15).toList(), hues.sorted())
        for (hue in hues) assertEquals(hue, ColorScheme.forCustomHue(hue).customHue)
    }

    @Test
    fun wrapsAndSnapsToNearestAnchor() {
        assertEquals(0, ColorScheme.forCustomHue(360).customHue)
        assertEquals(345, ColorScheme.forCustomHue(-15).customHue)
        assertEquals(15, ColorScheme.forCustomHue(8).customHue)
        assertEquals(0, ColorScheme.forCustomHue(359).customHue)
        assertTrue(ColorScheme.entries.filter { it.customHue == null }.isNotEmpty())
    }
}
