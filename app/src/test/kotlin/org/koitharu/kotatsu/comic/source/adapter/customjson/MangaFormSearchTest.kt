package org.koitharu.kotatsu.comic.source.adapter.customjson

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.koitharu.kotatsu.legado.LegadoUrl
import org.koitharu.kotatsu.legado.MangaJsonResponse

class MangaFormSearchTest {
    private val base = LegadoUrl.parse("https://library.example/")
    private val endpoint = LegadoUrl.parse("https://library.example/search?lang=ja")

    @Test fun formUsesSingleEncodedFieldAndFixedUrl() {
        val query = "中文 & a=1"
        val form = MangaSearchRequest.form(base, endpoint, "q", query)
        assertEquals(1, form.size)
        assertEquals("q", form.name(0))
        assertEquals(query, form.value(0))
        assertEquals(endpoint, MangaSearchRequest.build(base, endpoint, "q", "form", query))
        assertFalse(form.encodedValue(0).contains("&"))
        assertFalse(form.encodedValue(0).contains("="))
    }

    @Test fun formRejectsDuplicateQueryFieldAndUnsafeEndpoint() {
        assertTrue(runCatching {
            MangaSearchRequest.form(base, LegadoUrl.parse("https://library.example/search?q=old"), "q", "new")
        }.isFailure)
        assertTrue(runCatching {
            MangaSearchRequest.form(base, LegadoUrl.parse("https://outside.example/search"), "q", "new")
        }.isFailure)
        assertTrue(runCatching { MangaSearchRequest.form(base, endpoint, "q", "bad\nquery") }.isFailure)
    }

    @Test fun adapterUsesPostForSearchOnlyAndRespectsRevocation() = runBlocking {
        val calls = mutableListOf<String>()
        var allowed = true
        val adapter = MangaJsonAdapter(
            sourceId = "custom-json:form", name = "Fixture", base = base,
            searchEndpoint = endpoint, searchParameter = "q", searchMode = "form",
            searchRules = MangaJsonResponse.ListRules("items", "title", "url"),
            chapterRules = MangaJsonResponse.ListRules("items", "title", "url"),
            pageRules = MangaJsonResponse.PageRules("pages"), enabled = true,
            ensureSourceEnabled = {}, allowed = { allowed },
            loadForm = { url, form, html ->
                assertEquals(endpoint, url)
                assertEquals("a&b", form.value(0))
                assertFalse(html)
                calls += "POST"
                """{"items":[{"title":"Book","url":"/book"}]}"""
            },
            loadJson = { url ->
                assertEquals("/book", url.encodedPath)
                calls += "GET"
                """{"items":[{"title":"Chapter","url":"/chapter"}]}"""
            },
        )
        val work = adapter.search("a&b").single()
        assertEquals("Chapter", adapter.chapters(work).single().title)
        assertEquals(listOf("POST", "GET"), calls)
        allowed = false
        assertTrue(runCatching { adapter.search("a&b") }.isFailure)
        assertEquals(2, calls.size)
    }
}
