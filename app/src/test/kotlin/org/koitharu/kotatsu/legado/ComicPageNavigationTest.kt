package org.koitharu.kotatsu.legado

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ComicPageNavigationTest {

    @Test
    fun leftSwipeAdvancesOnePage() {
        assertEquals(4, ComicPageNavigation.targetIndex(3, 12, -180f, 56f))
    }

    @Test
    fun rightSwipeReturnsToPreviousPage() {
        assertEquals(2, ComicPageNavigation.targetIndex(3, 12, 180f, 56f))
    }

    @Test
    fun rightToLeftMangaSwipesAdvanceToNextPage() {
        assertEquals(4, ComicPageNavigation.targetIndex(3, 12, 180f, 56f, rightToLeft = true))
        assertEquals(2, ComicPageNavigation.targetIndex(3, 12, -180f, 56f, rightToLeft = true))
    }

    @Test
    fun rightToLeftSwipesAtChapterEdgesRequestAdjacentChapter() {
        assertEquals(1, ComicPageNavigation.chapterDelta(9, 10, 180f, 56f, rightToLeft = true))
        assertEquals(-1, ComicPageNavigation.chapterDelta(0, 10, -180f, 56f, rightToLeft = true))
        assertNull(ComicPageNavigation.chapterDelta(4, 10, 180f, 56f, rightToLeft = true))
    }

    @Test
    fun leftToRightSwipesAtChapterEdgesRequestAdjacentChapter() {
        assertEquals(1, ComicPageNavigation.chapterDelta(9, 10, -180f, 56f))
        assertEquals(-1, ComicPageNavigation.chapterDelta(0, 10, 180f, 56f))
        assertNull(ComicPageNavigation.chapterDelta(4, 10, -180f, 56f))
    }

    @Test
    fun gestureBelowThresholdDoesNotNavigate() {
        assertNull(ComicPageNavigation.targetIndex(3, 12, -55.9f, 56f))
        assertNull(ComicPageNavigation.targetIndex(3, 12, 55.9f, 56f))
    }

    @Test
    fun exactThresholdIsAccepted() {
        assertEquals(4, ComicPageNavigation.targetIndex(3, 12, -56f, 56f))
        assertEquals(2, ComicPageNavigation.targetIndex(3, 12, 56f, 56f))
    }

    @Test
    fun firstAndLastPageCannotNavigatePastChapterBounds() {
        assertNull(ComicPageNavigation.targetIndex(0, 12, 180f, 56f))
        assertNull(ComicPageNavigation.targetIndex(11, 12, -180f, 56f))
        assertNull(ComicPageNavigation.targetIndex(0, 12, -180f, 56f, rightToLeft = true))
        assertNull(ComicPageNavigation.targetIndex(11, 12, 180f, 56f, rightToLeft = true))
    }

    @Test
    fun onePageChapterNeverChangesIndex() {
        assertNull(ComicPageNavigation.targetIndex(0, 1, -180f, 56f))
        assertNull(ComicPageNavigation.targetIndex(0, 1, 180f, 56f))
        assertNull(ComicPageNavigation.targetIndex(0, 1, -180f, 56f, rightToLeft = true))
        assertNull(ComicPageNavigation.targetIndex(0, 1, 180f, 56f, rightToLeft = true))
    }
}
