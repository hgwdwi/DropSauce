package org.koitharu.kotatsu.search.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UnifiedWorkMatcherTest {
    private fun hit(id: String = "a") = UnifiedSearchHit(
        SearchWorkIdentity(SearchSourceIdentity.lnreader(id), "book"),
        "Book 1", "Author", SearchMedia.NOVEL, "en",
    )

    @Test fun normalizedMetadataMatches() {
        assertTrue(UnifiedWorkMatcher.matches(hit(), hit("b").copy(title = " ＢＯＯＫ　１ ", author = " AUTHOR ")))
    }

    @Test fun differentMetadataDoesNotMatch() {
        val a = hit()
        for (b in listOf(a.copy(title = "Book 2"), a.copy(author = "Other"), a.copy(language = "ja"), a.copy(media = SearchMedia.MANGA))) {
            assertFalse(UnifiedWorkMatcher.matches(a, b))
        }
    }

    @Test fun unknownMetadataStaysSeparate() {
        val a = hit()
        for (b in listOf(a.copy(author = null), a.copy(language = null), a.copy(language = "und"), a.copy(canGroup = false), a.copy(media = SearchMedia.UNKNOWN))) {
            assertFalse(UnifiedWorkMatcher.matches(b, b))
            assertEquals(2, UnifiedWorkMatcher.group(listOf(b, b)) { it }.size)
        }
    }

    @Test fun groupsPreserveOrderAndEveryVersion() {
        val a = hit()
        val b = hit("b").copy(title = "Different")
        val c = hit("c")
        assertEquals(listOf(listOf(a, c), listOf(b)), UnifiedWorkMatcher.group(listOf(a, b, c)) { it })
    }
}
