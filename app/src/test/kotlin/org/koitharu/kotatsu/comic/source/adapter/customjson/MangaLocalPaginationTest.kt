package org.koitharu.kotatsu.comic.source.adapter.customjson

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.koitharu.kotatsu.comic.source.ComicSourceEngine
import org.koitharu.kotatsu.comic.source.ComicSourceFailure
import org.koitharu.kotatsu.legado.LegadoUrl
import org.koitharu.kotatsu.legado.MangaJsonResponse

class MangaLocalPaginationTest {
    private var requests = 0
    private var allowed = true
    private val source = MangaJsonAdapter(
        sourceId = "custom-json:paged", name = "Fixture",
        base = LegadoUrl.parse("https://library.example/"),
        searchEndpoint = LegadoUrl.parse("https://library.example/search"),
        searchParameter = "q",
        searchRules = MangaJsonResponse.ListRules("items", "title", "url"),
        chapterRules = MangaJsonResponse.ListRules("items", "title", "url"),
        pageRules = MangaJsonResponse.PageRules("pages"),
        enabled = true, ensureSourceEnabled = {}, allowed = { allowed },
        loadJson = {
            requests++
            val items = (1..45).joinToString(",") { """{"title":"Book $it","url":"/book/$it"}""" }
            """{"items":[$items]}"""
        },
    )

    @Test fun exposesAllResultsWithoutRepeatingNetworkRequest() = runBlocking {
        val engine = ComicSourceEngine(listOf(source))
        val id = source.descriptor.id
        val first = engine.searchPage(id, "fixture")
        assertEquals(20, first.works.size)
        assertEquals(45, first.totalCount)
        val second = engine.searchPage(id, "fixture", requireNotNull(first.next))
        assertEquals(20, second.works.size)
        val third = engine.searchPage(id, "fixture", requireNotNull(second.next))
        assertEquals(5, third.works.size)
        assertNull(third.next)
        assertEquals((1..45).map { "Book $it" }, (first.works + second.works + third.works).map { it.title })
        assertEquals(1, requests)
    }

    @Test fun newSearchInvalidatesOldCursorEvenForSameQuery() = runBlocking {
        val engine = ComicSourceEngine(listOf(source))
        val id = source.descriptor.id
        val old = requireNotNull(engine.searchPage(id, "fixture").next)
        assertNotNull(engine.searchPage(id, "fixture").next)
        val stale = engine.searchPage(id, "fixture", old)
        assertEquals(ComicSourceFailure.REQUEST_FAILED, stale.failure)
        assertTrue(stale.works.isEmpty())
        assertEquals(2, requests)
    }

    @Test fun revokedSourceCannotReturnCachedContinuation() = runBlocking {
        val engine = ComicSourceEngine(listOf(source))
        val id = source.descriptor.id
        val cursor = requireNotNull(engine.searchPage(id, "fixture").next)
        allowed = false
        val revoked = engine.searchPage(id, "fixture", cursor)
        assertEquals(ComicSourceFailure.REQUEST_FAILED, revoked.failure)
        assertTrue(revoked.works.isEmpty())
        assertEquals(1, requests)
    }
}
