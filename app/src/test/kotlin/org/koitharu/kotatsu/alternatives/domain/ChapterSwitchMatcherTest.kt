package org.koitharu.kotatsu.alternatives.domain

import org.junit.Assert.*
import org.junit.Test

class ChapterSwitchMatcherTest {
    private val original = ChapterSwitchMatcher.Chapter(1, "Chapter 12", 12f, 2)

    @Test fun exactTitleAndNumberMatch() {
        val target = original.copy(id = 7, title = " ＣＨＡＰＴＥＲ　１２ ")
        assertEquals(ChapterSwitchMatcher.Result.Unique(target, ChapterSwitchMatcher.Confidence.TITLE_AND_NUMBER),
            ChapterSwitchMatcher.match(original, listOf(target)))
    }

    @Test fun titleOnlyAndVolumeNumberFallbacksAreExplicit() {
        val target = original.copy(id = 8, number = 0f, volume = 0)
        assertEquals(ChapterSwitchMatcher.Result.Unique(target, ChapterSwitchMatcher.Confidence.TITLE),
            ChapterSwitchMatcher.match(original, listOf(target)))
        val unnamed = original.copy(id = 9, title = null)
        assertEquals(ChapterSwitchMatcher.Result.Unique(unnamed, ChapterSwitchMatcher.Confidence.VOLUME_AND_NUMBER),
            ChapterSwitchMatcher.match(original, listOf(unnamed)))
    }

    @Test fun conflictingVolumeNumberOrTitleDoesNotMatch() {
        for (candidate in listOf(original.copy(volume = 3), original.copy(number = 13f),
            original.copy(title = "Unrelated"), original.copy(title = null, volume = 0))) {
            assertEquals(ChapterSwitchMatcher.Result.NoMatch, ChapterSwitchMatcher.match(original, listOf(candidate)))
        }
    }

    @Test fun duplicateBranchesAreAmbiguous() {
        assertEquals(ChapterSwitchMatcher.Result.Ambiguous,
            ChapterSwitchMatcher.match(original, listOf(original.copy(id = 8), original.copy(id = 9))))
    }

    @Test fun noOrdinalOrPercentGuessForMissingMetadata() {
        val unnamed = original.copy(title = null, number = 0f, volume = 0)
        assertEquals(ChapterSwitchMatcher.Result.NoMatch,
            ChapterSwitchMatcher.match(unnamed, listOf(unnamed.copy(id = 4))))
    }

    @Test fun workMetadataConflictsAreRejected() {
        assertTrue(ChapterSwitchMatcher.sameWorkTitle("Ｂｏｏｋ", "book"))
        assertFalse(ChapterSwitchMatcher.sameWorkTitle("Book 1", "Book 2"))
        assertFalse(ChapterSwitchMatcher.compatibleAuthors(setOf("Author A"), setOf("Author B")))
        assertTrue(ChapterSwitchMatcher.compatibleAuthors(setOf("Author A"), emptySet()))
    }
}
