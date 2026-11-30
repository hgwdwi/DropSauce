package org.koitharu.kotatsu.reader.ui.epub

import org.junit.Assert.*
import org.junit.Test

class VerticalPageGeometryTest {
    @Test fun rightmostColumnComesFirst() {
        val geometry = VerticalPageGeometry(160f, 160f, 10f, 20f, 30f)
        assertEquals(7, geometry.rows)
        assertEquals(4, geometry.columns)
        assertTrue(geometry.centerX(0) > geometry.centerX(1))
        assertTrue(geometry.centerY(0) < geometry.centerY(1))
    }

    @Test fun drawingCentersRoundTripToSourceOffsets() {
        val text = "日本語12\n次の列"
        val geometry = VerticalPageGeometry(160f, 160f, 10f, 20f, 30f)
        val page = VerticalNovelLayout.paginate(text, geometry.rows, geometry.columns).single()
        for ((col, column) in page.columns.withIndex()) {
            for ((row, token) in column.tokens.withIndex()) {
                val hit = geometry.tokenAt(page, geometry.centerX(col), geometry.centerY(row))
                if (token.orientation == VerticalNovelLayout.Orientation.BREAK) assertNull(hit)
                else assertEquals(token, hit)
            }
        }
        assertNull(geometry.tokenAt(page, 0f, 0f))
        assertNull(geometry.tokenAt(page, Float.NaN, 20f))
        assertNull(geometry.tokenAt(page, geometry.centerX(3), geometry.centerY(0)))
    }

    @Test fun tinyViewportDoesNotForceClippedCells() {
        val geometry = VerticalPageGeometry(20f, 20f, 10f, 20f, 30f)
        assertFalse(geometry.canLayout)
        assertEquals(0, geometry.rows)
        assertEquals(0, geometry.columns)
    }
}
