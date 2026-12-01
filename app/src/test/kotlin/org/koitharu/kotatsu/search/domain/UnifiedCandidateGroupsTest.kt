package org.koitharu.kotatsu.search.domain

import org.junit.Assert.*
import org.junit.Test

class UnifiedCandidateGroupsTest {
    private fun hit(source: String, language: String? = "ja", title: String = "Book 1") =
        UnifiedSearchHit(SearchWorkIdentity(SearchSourceIdentity.lnreader(source), "book"),
            title, "Author", SearchMedia.NOVEL, language)

    @Test fun normalizedMatchingMetadataPreservesEveryVersion() {
        val a = hit("a")
        val b = hit("b", title = " ＢＯＯＫ　１ ")
        val group = UnifiedCandidateGroups.group(listOf(a, b)) { it }.single()
        assertEquals(UnifiedCandidateGroups.Confidence.SAME_METADATA, group.confidence)
        assertEquals(2, group.sourceCount)
        assertEquals(listOf(a, b), group.entries)
    }

    @Test fun unknownLanguageIsExplicitlyProvisional() {
        val a = hit("a")
        val b = hit("b", null)
        val group = UnifiedCandidateGroups.group(listOf(a, b)) { it }.single()
        assertEquals(UnifiedCandidateGroups.Confidence.LANGUAGE_UNVERIFIED, group.confidence)
    }

    @Test fun conflictingLanguagesCannotBeBridgedByUnknownLanguage() {
        val a = hit("a")
        val b = hit("b", "zh")
        val c = hit("c", null)
        val d = hit("d")
        val groups = UnifiedCandidateGroups.group(listOf(a, b, c, d)) { it }
        assertEquals(listOf(listOf(a, d), listOf(b), listOf(c)), groups.map { it.entries })
    }

    @Test fun differentVolumesMediaAndMissingAuthorsStaySeparate() {
        val a = hit("a")
        val entries = listOf(a, hit("b", title = "Book 2"), hit("c").copy(media = SearchMedia.MANGA),
            hit("d").copy(author = null), hit("e").copy(canGroup = false))
        assertEquals(entries.size, UnifiedCandidateGroups.group(entries) { it }.size)
    }

    @Test fun sameSourceAlternativesAreNotCollapsed() {
        val a = hit("a")
        val b = a.copy(identity = a.identity.copy(nativeId = "other"))
        assertEquals(2, UnifiedCandidateGroups.group(listOf(a, b)) { it }.size)
    }
}
