package org.koitharu.kotatsu.comic.source.adapter.customjson

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.koitharu.kotatsu.comic.source.ComicSourceEngine

class MangaMixedResponseTest {
    private val raw = """
        {"schemaVersion":1,"media":"manga-json","name":"Mixed fixture",
         "baseUrl":"https://library.example/","searchEndpoint":"/search","searchParameter":"q",
         "search":{"format":"html","rows":".book","title":"a","link":"a"},
         "chapters":{"rows":"chapters","title":"name","link":"url"},
         "pages":{"format":"html","rows":".reader img","link":"data-src"},
         "cdn":"https://images.example/"}
    """.trimIndent()

    @Test fun explicitStagesUseExistingRestrictedExtractors() = runBlocking {
        val config = MangaJsonConfig.parse(raw)
        val calls = mutableListOf<String>()
        val adapter = MangaJsonAdapter(
            sourceId = "custom-json:mixed", name = config.name, base = config.base(),
            searchEndpoint = config.endpoint(), searchParameter = config.searchParameter,
            searchRules = config.search.rules(), chapterRules = config.chapters.rules(), pageRules = config.pages.rules(),
            cdn = config.imageCdn(), enabled = true, ensureSourceEnabled = {}, allowed = { true },
            htmlSearchRules = config.search.htmlRules(), htmlChapterRules = config.chapters.htmlRules(),
            htmlPageRules = config.pages.htmlRules(),
            loadHtml = { url ->
                calls += "html:" + url.encodedPath
                when (url.encodedPath) {
                    "/search" -> """<div class="book"><a href="/book">One</a></div><script>ignored()</script>"""
                    "/chapter" -> """<div class="reader"><img data-src="https://images.example/1.png"><img data-src="/2.png"></div>"""
                    else -> error("Unexpected HTML request")
                }
            },
            loadJson = { url ->
                calls += "json:" + url.encodedPath
                require(url.encodedPath == "/book")
                """{"chapters":[{"name":"Chapter 1","url":"/chapter"}]}"""
            },
        )
        val engine = ComicSourceEngine(listOf(adapter))
        val work = engine.search("book", listOf(adapter.descriptor.id)).single().works.single()
        val chapter = engine.chapters(work).single()
        val pages = engine.pages(chapter)
        assertEquals(listOf("https://images.example/1.png", "https://library.example/2.png"), pages.map { it.url })
        assertEquals(listOf("html:/search", "json:/book", "html:/chapter"), calls)
    }

    @Test fun unknownFormatUnsafeSelectorsAndInvalidImageAttributeRejected() {
        for (invalid in listOf(
            raw.replace("\"html\"", "\"javascript\""),
            raw.replace(".book", "div:has(a)"),
            raw.replace("data-src", "onclick"),
            raw.replace("\"link\":\"data-src\"", "\"link\":null"),
        )) assertTrue(runCatching { MangaJsonConfig.parse(invalid) }.isFailure)
    }

    @Test fun omittedFormatPreservesJsonRules() {
        val config = MangaJsonConfig.parse(raw.replace("\"format\":\"html\",", "")
            .replace(".book", "items").replace(".reader img", "pages").replace("data-src", "url"))
        assertNull(config.search.htmlRules())
        assertNull(config.pages.htmlRules())
    }
}
