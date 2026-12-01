package org.koitharu.kotatsu.search.domain

import org.junit.Assert.*
import org.junit.Test

class MangaGroupFilterTest {
    private fun hit(id: String, language: String? = "ja", media: SearchMedia = SearchMedia.MANGA) =
        UnifiedSearchHit(SearchWorkIdentity(SearchSourceIdentity.mihon(id, 1), "book"),
            "Book", "Author", media, language)

    @Test fun excludesNovelHitsAndKeepsUnknownMediaSeparate() {
        val input = listOf(hit("a"), hit("b"), hit("c", media = SearchMedia.NOVEL),
            hit("d", media = SearchMedia.UNKNOWN))
        val groups = MangaGroupFilter.apply(input, MangaGroupFilter.Filter()) { it }
        assertEquals(listOf(listOf(input[0], input[1]), listOf(input[3])), groups.map { it.entries })
    }

    @Test fun filtersDeclaredLanguageAndUnknownLanguageIndependently() {
        val input = listOf(hit("a"), hit("b", "zh"), hit("c", null))
        assertEquals(listOf("", "ja", "zh"), MangaGroupFilter.languages(input) { it })
        assertEquals(listOf(input[1]), MangaGroupFilter.apply(input, MangaGroupFilter.Filter("zh")) { it }.flatMap { it.entries })
        assertEquals(listOf(input[2]), MangaGroupFilter.apply(input, MangaGroupFilter.Filter("")) { it }.flatMap { it.entries })
    }

    @Test fun multipleSourceFilterCountsDistinctSources() {
        val a = hit("a")
        val alternative = a.copy(identity = a.identity.copy(nativeId = "second"))
        val group = MangaGroupFilter.apply(listOf(a, alternative, hit("b"), hit("c", "zh")),
            MangaGroupFilter.Filter(multipleSources = true)) { it }.single()
        assertEquals(2, group.sourceCount)
        assertEquals(3, group.entries.size)
        assertTrue(MangaGroupFilter.apply(listOf(a, alternative),
            MangaGroupFilter.Filter(multipleSources = true)) { it }.isEmpty())
    }

    @Test fun knownLanguageConflictsDoNotMerge() {
        val input = listOf(hit("a"), hit("b", "zh"), hit("c", null))
        assertEquals(3, MangaGroupFilter.apply(input, MangaGroupFilter.Filter()) { it }.size)
    }
}
