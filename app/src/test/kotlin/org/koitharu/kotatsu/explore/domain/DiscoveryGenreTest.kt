package org.koitharu.kotatsu.explore.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscoveryGenreTest {
    @Test fun multilingualAliasesResolveToSameGenre() {
        assertEquals(setOf(DiscoveryGenre.ROMANCE), DiscoveryGenre.classify(listOf("恋愛", "爱情", "ROMANCE")))
        assertTrue(DiscoveryGenre.SCHOOL.matches("  Ｓｃｈｏｏｌ　Ｌｉｆｅ  "))
        assertTrue(DiscoveryGenre.SCIENCE_FICTION.matches("Sci-Fi"))
    }

    @Test fun unknownAndCompoundLabelsAreNotGuessed() {
        assertEquals(emptySet<DiscoveryGenre>(), DiscoveryGenre.classify(listOf("original", "romance mystery")))
        assertFalse(DiscoveryGenre.ACTION.matches("live action"))
    }

    @Test fun multipleGenresPreserveIndependentMembership() {
        assertEquals(setOf(DiscoveryGenre.ROMANCE, DiscoveryGenre.FANTASY),
            DiscoveryGenre.classify(listOf("恋爱", "ファンタジー", "romance")))
    }
}
