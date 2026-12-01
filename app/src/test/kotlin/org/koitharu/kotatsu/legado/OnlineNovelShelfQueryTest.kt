package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Test

class OnlineNovelShelfQueryTest {
    private fun row(id: String, title: String, author: String?, group: String?,
                    source: String?, added: Long, updated: Long?) =
        OnlineNovelShelfQuery.Metadata(
            OnlineNovelShelfStore.Entry("https://example.com", "a".repeat(64),
                "https://example.com/book/$id", title, author, added, group),
            source, updated != null, updated,
        )

    private val a = row("a", "Alpha", "Zoe", "轻小说", "Fixture", 1, 20)
    private val b = row("b", "Beta", "Amy", null, "Other", 3, null)
    private val c = row("c", "Gamma", null, "轻小说", null, 2, 10)
    private val rows = listOf(b, c, a)

    private fun select(query: String = "", status: OnlineNovelShelfQuery.Status = OnlineNovelShelfQuery.Status.ALL,
                       sort: OnlineNovelShelfQuery.Sort = OnlineNovelShelfQuery.Sort.RECENT, group: String? = null) =
        OnlineNovelShelfQuery.select(rows, query, status, sort, group) { it }

    @Test fun searchMatchesTitleAuthorSourceAndGroup() {
        assertEquals(listOf(a), select(" ALPHA "))
        assertEquals(listOf(b), select("amy"))
        assertEquals(listOf(a), select("fixture"))
        assertEquals(listOf(a, c), select("轻小说"))
    }

    @Test fun combinesGroupStatusAndSearch() {
        assertEquals(listOf(c), select("gamma", OnlineNovelShelfQuery.Status.UNAVAILABLE, group = "轻小说"))
        assertEquals(listOf(b), select(status = OnlineNovelShelfQuery.Status.NO_POSITION, group = ""))
        assertTrue(select("missing").isEmpty())
    }

    @Test fun resumeCacheFilterComposesWithLabelsGroupsAndReadingStatus() {
        val cached = a.copy(entry = a.entry.copy(labels = listOf("Fantasy")),
            resumeCache = OnlineNovelShelfQuery.CacheEvidence.PRESENT)
        val missing = b.copy(resumeCache = OnlineNovelShelfQuery.CacheEvidence.ABSENT)
        val unknown = c.copy(resumeCache = OnlineNovelShelfQuery.CacheEvidence.UNKNOWN)
        val items = listOf(cached, missing, unknown)
        assertEquals(listOf(cached), OnlineNovelShelfQuery.select(items, "alpha",
            OnlineNovelShelfQuery.Status.HAS_POSITION, OnlineNovelShelfQuery.Sort.TITLE,
            "轻小说", "Fantasy", OnlineNovelShelfQuery.CacheFilter.PRESENT) { it })
        assertEquals(listOf(missing), OnlineNovelShelfQuery.select(items, "",
            OnlineNovelShelfQuery.Status.ALL, OnlineNovelShelfQuery.Sort.TITLE,
            null, cache = OnlineNovelShelfQuery.CacheFilter.ABSENT) { it })
        assertEquals(listOf(unknown), OnlineNovelShelfQuery.select(items, "",
            OnlineNovelShelfQuery.Status.ALL, OnlineNovelShelfQuery.Sort.TITLE,
            null, cache = OnlineNovelShelfQuery.CacheFilter.UNKNOWN) { it })
    }

    @Test fun defaultCacheFilterPreservesLegacyQueryResults() {
        assertEquals(listOf(a, c, b), select())
        assertTrue(OnlineNovelShelfQuery.select(rows, "",
            OnlineNovelShelfQuery.Status.ALL, OnlineNovelShelfQuery.Sort.TITLE,
            null, cache = OnlineNovelShelfQuery.CacheFilter.ABSENT) { it }.isEmpty())
    }

    @Test fun sortsByRecentAddedTitleAndAuthor() {
        assertEquals(listOf(a, c, b), select())
        assertEquals(listOf(b, c, a), select(sort = OnlineNovelShelfQuery.Sort.ADDED))
        assertEquals(listOf(a, b, c), select(sort = OnlineNovelShelfQuery.Sort.TITLE))
        assertEquals(listOf(b, a, c), select(sort = OnlineNovelShelfQuery.Sort.AUTHOR))
    }

    @Test fun labelSearchAndFilterComposeWithExistingFilters() {
        val labeled = a.copy(entry = a.entry.copy(labels = listOf("Fantasy", "Reading")))
        val other = b.copy(entry = b.entry.copy(labels = listOf("Fantasy")))
        val items = listOf(labeled, other, c)
        assertEquals(listOf(labeled, other), OnlineNovelShelfQuery.select(items, "fantasy",
            OnlineNovelShelfQuery.Status.ALL, OnlineNovelShelfQuery.Sort.TITLE, null) { it })
        assertEquals(listOf(labeled), OnlineNovelShelfQuery.select(items, "",
            OnlineNovelShelfQuery.Status.HAS_POSITION, OnlineNovelShelfQuery.Sort.TITLE, "轻小说", "Fantasy") { it })
        assertEquals(listOf(c), OnlineNovelShelfQuery.select(items, "",
            OnlineNovelShelfQuery.Status.ALL, OnlineNovelShelfQuery.Sort.TITLE, null, "") { it })
    }
}
