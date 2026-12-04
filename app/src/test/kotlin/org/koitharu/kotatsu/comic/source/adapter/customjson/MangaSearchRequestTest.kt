package org.koitharu.kotatsu.comic.source.adapter.customjson

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.koitharu.kotatsu.legado.LegadoUrl
import org.koitharu.kotatsu.legado.MangaJsonResponse

class MangaSearchRequestTest {
    private val base = LegadoUrl.parse("https://library.example/")
    private val endpoint = LegadoUrl.parse("https://library.example/search/")

    @Test fun pathModeEncodesOneSegmentWithoutChangingOrigin() {
        val url = MangaSearchRequest.build(base, endpoint, "", "path", "中文 & a?b#c")
        assertEquals("library.example", url.host)
        assertEquals(listOf("search", "中文 & a?b#c"), url.pathSegments)
        assertNull(url.query)
        assertNull(url.fragment)
    }

    @Test fun queryModePreservesExistingParametersAndEncoding() {
        val target = LegadoUrl.parse("https://library.example/search?lang=ja")
        val url = MangaSearchRequest.build(base, target, "q", "query", "a&b")
        assertEquals("ja", url.queryParameter("lang"))
        assertEquals("a&b", url.queryParameter("q"))
    }

    @Test fun rejectsTraversalWrongModeAndAmbiguousEndpoints() {
        for (query in listOf(".", "..", "../x", "a/b", "a\\b", "%2e%2e", "\n")) {
            assertTrue(runCatching { MangaSearchRequest.build(base, endpoint, "", "path", query) }.isFailure)
        }
        assertTrue(runCatching { MangaSearchRequest.validate(base, endpoint, "q", "path") }.isFailure)
        assertTrue(runCatching { MangaSearchRequest.validate(base, endpoint, "", "script") }.isFailure)
        assertTrue(runCatching {
            MangaSearchRequest.validate(base, LegadoUrl.parse("https://outside.example/search/"), "", "path")
        }.isFailure)
        assertTrue(runCatching {
            MangaSearchRequest.validate(base, LegadoUrl.parse("https://library.example/search"), "", "path")
        }.isFailure)
    }

    @Test fun adapterUsesSamePathRequestBuilder() = runBlocking {
        val seen = mutableListOf<String>()
        val adapter = MangaJsonAdapter(
            sourceId = "custom-json:path", name = "Fixture", base = base,
            searchEndpoint = endpoint, searchParameter = "",
            searchRules = MangaJsonResponse.ListRules("items", "title", "url"),
            chapterRules = MangaJsonResponse.ListRules("items", "title", "url"),
            pageRules = MangaJsonResponse.PageRules("pages"),
            enabled = true, ensureSourceEnabled = {}, allowed = { true },
            searchMode = "path",
            loadJson = { url ->
                seen += url.toString()
                """{"items":[{"title":"Book","url":"/book"}]}"""
            },
        )
        assertEquals("Book", adapter.search("中文").single().title)
        assertEquals(MangaSearchRequest.build(base, endpoint, "", "path", "中文").toString(), seen.single())
    }
}
