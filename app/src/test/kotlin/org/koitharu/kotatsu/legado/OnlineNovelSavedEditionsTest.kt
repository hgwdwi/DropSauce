package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Test

class OnlineNovelSavedEditionsTest {
    private fun entry(id: String, title: String = "物語", author: String? = "作者",
                      source: String = "https://example.com", added: Long = 1) =
        OnlineNovelShelfStore.Entry(source, "a".repeat(64), "$source/book/$id", title, author, added)

    @Test fun exactNormalizedTitleAndAuthorEvidenceRanksBeforeUnknownAndConflict() {
        val anchor = entry("a", "Ａ Story", "Writer")
        val match = entry("b", "a story", "writer", "https://other.example")
        val unknown = entry("c", "A  Story", null)
        val conflict = entry("d", "A Story", "Other")
        val different = entry("e", "A Story 2", "Writer")
        val result = OnlineNovelSavedEditions.match(anchor, listOf(conflict, different, unknown, match, anchor))
        assertEquals(listOf(match, unknown, conflict), result.map { it.entry })
        assertEquals(OnlineNovelSavedEditions.Evidence.entries, result.map { it.evidence })
    }

    @Test fun identityIsSourceAndBookUrlAndDuplicateCandidatesAreSuppressed() {
        val anchor = entry("a")
        val sameIdentity = anchor.copy(group = "changed")
        val alternative = entry("a", source = "https://other.example")
        assertEquals(listOf(alternative), OnlineNovelSavedEditions.match(anchor,
            listOf(anchor, sameIdentity, alternative, alternative)).map { it.entry })
    }

    @Test fun titleOnlyDoesNotAssertSameWorkAndBlankTitleHasNoCandidates() {
        val anchor = entry("a", author = null)
        val other = entry("b")
        assertEquals(OnlineNovelSavedEditions.Evidence.TITLE_ONLY,
            OnlineNovelSavedEditions.match(anchor, listOf(other)).single().evidence)
        assertTrue(OnlineNovelSavedEditions.match(anchor.copy(title = " "), listOf(other)).isEmpty())
    }
}
