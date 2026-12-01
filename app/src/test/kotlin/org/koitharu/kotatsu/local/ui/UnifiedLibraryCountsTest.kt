package org.koitharu.kotatsu.local.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import org.koitharu.kotatsu.local.data.LocalShelf

class UnifiedLibraryCountsTest {
    @Test fun localUnknownFilesAreNotMisclassified() {
        val counts = UnifiedLibraryCounts.local(listOf(LocalShelf.COMICS, LocalShelf.NOVELS, LocalShelf.ALL, LocalShelf.NOVELS))
        assertEquals(UnifiedLibraryCounts.Local(1, 2, 1), counts)
        assertEquals(4, counts.total)
    }

    @Test fun favouriteMembershipDuplicatesAreCountedOnce() {
        val counts = UnifiedLibraryCounts.favourites(listOf(
            1L to LocalShelf.COMICS,
            1L to LocalShelf.COMICS,
            2L to LocalShelf.NOVELS,
            3L to LocalShelf.ALL,
        ))
        assertEquals(UnifiedLibraryCounts.Favourites(1, 1, 1), counts)
        assertEquals(3, counts.total)
    }

    @Test fun unknownLocalFavouritesAreNotMisclassifiedAsComics() {
        val counts = UnifiedLibraryCounts.favourites(listOf(
            10L to LocalShelf.NOVELS,
            11L to LocalShelf.ALL,
        ))
        assertEquals(UnifiedLibraryCounts.Favourites(0, 1, 1), counts)
    }

    @Test fun emptyCollectionsHaveZeroCounts() {
        assertEquals(0, UnifiedLibraryCounts.local(emptyList()).total)
        assertEquals(0, UnifiedLibraryCounts.favourites(emptyList()).total)
    }
}
