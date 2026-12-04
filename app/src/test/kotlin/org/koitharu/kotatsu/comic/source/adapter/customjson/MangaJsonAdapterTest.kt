package org.koitharu.kotatsu.comic.source.adapter.customjson

import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.koitharu.kotatsu.comic.source.ComicSourceEngine
import org.koitharu.kotatsu.comic.source.ComicSourceKind
import org.koitharu.kotatsu.comic.source.ComicWork
import org.koitharu.kotatsu.legado.LegadoUrl
import org.koitharu.kotatsu.legado.MangaJsonResponse

class MangaJsonAdapterTest {
    private val base = LegadoUrl.parse("https://library.example/")
    private val visited = mutableListOf<HttpUrl>()
    private var allowed = true
    private var imageRequests = 0

    private fun adapter(enabled: Boolean = true) = MangaJsonAdapter(
        sourceId = "custom-json:fixture",
        name = "Fixture",
        base = base,
        searchEndpoint = LegadoUrl.parse("https://library.example/api/search"),
        searchParameter = "q",
        searchRules = MangaJsonResponse.ListRules("items", "title", "url"),
        chapterRules = MangaJsonResponse.ListRules("items", "title", "url"),
        pageRules = MangaJsonResponse.PageRules("pages"),
        cdn = LegadoUrl.parse("https://images.example/"),
        enabled = enabled,
        ensureSourceEnabled = {},
        allowed = { allowed },
        loadJson = { url ->
            visited += url
            when (url.encodedPath) {
                "/api/search" -> """{"items":[{"title":"Book","url":"/book"}]}"""
                "/book" -> """{"items":[{"title":"Chapter","url":"/chapter"}]}"""
                "/chapter" -> """{"pages":["https://images.example/one.webp","/two.png"]}"""
                else -> error("Unexpected endpoint")
            }
        },
        loadImage = { url ->
            imageRequests++
            Response.Builder().request(Request.Builder().url(url).build())
                .protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("fixture".toResponseBody()).build()
        },
    )

    @Test fun searchThroughEngineThenDirectoryAndPageContent() = runBlocking {
        val source = adapter()
        val engine = ComicSourceEngine(listOf(source))
        assertEquals(ComicSourceKind.CUSTOM_JSON, engine.sources().single().kind)
        val result = engine.search("a&b 中文", listOf(source.descriptor.id)).single()
        val work = result.works.single()
        assertEquals("a&b 中文", visited.single().queryParameter("q"))
        val chapter = source.chapters(work).single()
        val pages = source.pages(chapter)
        assertEquals(listOf("https://images.example/one.webp", "https://library.example/two.png"), pages.map { it.url })
        assertEquals(0, imageRequests)
        val content = source.loadPageContent(pages.first())
        requireNotNull(content.response).use { assertEquals("fixture", it.body.string()) }
        assertEquals(1, imageRequests)
    }

    @Test fun disabledAndRevokedSourcesNeverRequest() = runBlocking {
        assertTrue(runCatching { adapter(false).search("book") }.isFailure)
        val source = adapter()
        allowed = false
        assertTrue(runCatching { source.search("book") }.isFailure)
        assertTrue(visited.isEmpty())
    }

    @Test fun crossOriginWorkAndForgedPagesRejected() = runBlocking {
        val source = adapter()
        assertTrue(runCatching {
            source.chapters(ComicWork(source.descriptor.id, "Outside", "https://outside.example/book"))
        }.isFailure)
        assertTrue(visited.isEmpty())
        val work = source.search("book").single()
        val page = source.pages(source.chapters(work).single()).first()
        assertTrue(runCatching { source.loadPageContent(page.copy(url = "https://images.example/forged.png")) }.isFailure)
        allowed = false
        assertTrue(runCatching { source.loadPageContent(page) }.isFailure)
        assertEquals(0, imageRequests)
    }
}
