package org.koitharu.kotatsu.legado

import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.pow

class OnlineReaderColorRolesTest {
    private fun luminance(argb: Long): Double {
        fun linear(shift: Int): Double {
            val c = ((argb shr shift) and 255L).toDouble() / 255.0
            return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * linear(16) + 0.7152 * linear(8) + 0.0722 * linear(0)
    }

    private fun checkPair(a: Long, b: Long, minimum: Double) {
        val x = luminance(a)
        val y = luminance(b)
        val ratio = (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05)
        assertTrue("Contrast ${a.toString(16)}/${b.toString(16)} = $ratio", ratio >= minimum)
    }

    @Test fun fixedReaderPageColorsRemainStable() {
        assertEquals(listOf(0xFFF5EEDDL, 0xFF22252AL, 0xFF000000L, 0xFFE5EFDCL),
            OnlineReaderColorRoles.fixed.map { it.background })
        assertEquals(listOf(0xFF302B23L, 0xFFE5E7EBL, 0xFFD8D8D8L, 0xFF26362BL),
            OnlineReaderColorRoles.fixed.map { it.foreground })
    }

    @Test fun normalTextAndControlRolesMeetContrastThresholds() {
        for (r in OnlineReaderColorRoles.fixed) {
            listOf(r.foreground to r.background, r.muted to r.background,
                r.muted to r.container, r.accent to r.background, r.onAccent to r.accent,
                r.foreground to r.container, r.error to r.background, r.onError to r.error,
                r.foreground to r.errorContainer).forEach { (a, b) -> checkPair(a, b, 4.5) }
            checkPair(r.outline, r.background, 3.0)
            checkPair(r.outline, r.container, 3.0)
        }
    }
}
