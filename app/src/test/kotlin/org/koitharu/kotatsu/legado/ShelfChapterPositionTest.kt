package org.koitharu.kotatsu.legado

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShelfChapterPositionTest {
    @Test
    fun validDirectoryPositions() {
        assertEquals(0.25f, requireNotNull(ShelfChapterPosition.fraction(1, 4)), 0f)
        assertEquals(1f, requireNotNull(ShelfChapterPosition.fraction(4, 4)), 0f)
        assertEquals(1f, requireNotNull(ShelfChapterPosition.fraction(1, 1)), 0f)
    }

    @Test
    fun missingOrInconsistentDirectoryHasNoIndicator() {
        assertNull(ShelfChapterPosition.fraction(0, 4))
        assertNull(ShelfChapterPosition.fraction(1, 0))
        assertNull(ShelfChapterPosition.fraction(5, 4))
        assertNull(ShelfChapterPosition.fraction(-1, -1))
    }
}
