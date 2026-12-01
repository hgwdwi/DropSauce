package org.koitharu.kotatsu.reader.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ScrubPreviewPlacementTest {
    @Test
    fun topAndBottomDocksChooseAvailableSide() {
        assertEquals(ScrubPreviewPlacement.Vertical(168, true),
            ScrubPreviewPlacement.vertical(100, 800, 110, 50, 200, 8))
        assertEquals(ScrubPreviewPlacement.Vertical(592, false),
            ScrubPreviewPlacement.vertical(100, 800, 800, 50, 200, 8))
    }

    @Test
    fun shortWindowClampsPreview() {
        assertEquals(ScrubPreviewPlacement.Vertical(100, false),
            ScrubPreviewPlacement.vertical(100, 240, 220, 50, 220, 8))
        assertEquals(100, ScrubPreviewPlacement.vertical(100, 120, 140, 40, 200, 8).y)
    }
}
