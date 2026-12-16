package io.github.hgwdwi.tsubakireader.next.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MangaChapterBoundaryPolicyTest {
    @Test fun windowScalesConservativelyWithChapterLength() {
        assertEquals(0, chapterBoundaryLookAhead(0))
        assertEquals(1, chapterBoundaryLookAhead(1))
        assertEquals(2, chapterBoundaryLookAhead(5))
        assertEquals(3, chapterBoundaryLookAhead(12))
        assertEquals(4, chapterBoundaryLookAhead(24))
        assertEquals(4, chapterBoundaryLookAhead(2_000))
    }

    @Test fun prefetchOnlyWhenNearTheEndOfTheActiveChapter() {
        assertFalse(shouldWarmNextChapter(0, 1, 8, 12, false))
        assertTrue(shouldWarmNextChapter(0, 1, 9, 12, false))
        assertTrue(shouldWarmNextChapter(0, 1, 11, 12, false))
        assertFalse(shouldWarmNextChapter(0, 1, 2, 5, false))
        assertTrue(shouldWarmNextChapter(0, 1, 3, 5, false))
        assertTrue(shouldWarmNextChapter(0, 1, 0, 1, false))
    }

    @Test fun rejectsLockedInvalidAndNonAdjacentTargets() {
        assertFalse(shouldWarmNextChapter(0, 1, 11, 12, true))
        assertFalse(shouldWarmNextChapter(0, 2, 11, 12, false))
        assertFalse(shouldWarmNextChapter(1, 0, 11, 12, false))
        assertFalse(shouldWarmNextChapter(1, 1, 11, 12, false))
        assertFalse(shouldWarmNextChapter(0, 1, -1, 12, false))
        assertFalse(shouldWarmNextChapter(0, 1, 12, 12, false))
        assertFalse(shouldWarmNextChapter(0, 1, 0, 0, false))
    }
}
