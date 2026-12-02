package org.koitharu.kotatsu.legado

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ComicChapterNavigationTest {

    @Test
    fun movesToPreviousAndNextDirectoryEntries() {
        assertEquals(1, ComicChapterNavigation.targetChapterIndex(2, 5, -1))
        assertEquals(3, ComicChapterNavigation.targetChapterIndex(2, 5, 1))
    }

    @Test
    fun firstAndLastChapterRespectDirectoryBounds() {
        assertNull(ComicChapterNavigation.targetChapterIndex(0, 5, -1))
        assertNull(ComicChapterNavigation.targetChapterIndex(4, 5, 1))
    }

    @Test
    fun oneChapterWorkHasNoAdjacentChapter() {
        assertNull(ComicChapterNavigation.targetChapterIndex(0, 1, -1))
        assertNull(ComicChapterNavigation.targetChapterIndex(0, 1, 1))
    }

    @Test
    fun rejectsInvalidCurrentChapterAndDirection() {
        assertTrue(runCatching { ComicChapterNavigation.targetChapterIndex(-1, 5, 1) }.isFailure)
        assertTrue(runCatching { ComicChapterNavigation.targetChapterIndex(5, 5, -1) }.isFailure)
        assertTrue(runCatching { ComicChapterNavigation.targetChapterIndex(0, 5, 0) }.isFailure)
    }
}
