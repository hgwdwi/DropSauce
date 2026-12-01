package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Test

class MangaWorkshopSourceTest {
    private val raw = MangaWorkshopSource.template.replace("example.invalid", "library.example")
    private val search = """<div class="book"><a href="/book/1">Manga A</a></div>
        <div class="book"><a href="/book/2">Manga B</a></div>"""
    private val toc = """<div class="chapter"><a href="/chapter/1">Chapter 1</a></div>
        <div class="chapter"><a href="/chapter/2">Chapter 2</a></div>"""
    private val pages = """<div class="reader"><img src="/images/002.jpg"><img src="/images/001.jpg">
        <img src="/images/003.png"></div>"""

    @Test fun acceptsVersionedMangaDraftAndEncodesQuery() {
        val source = MangaWorkshopSource.parse(raw)
        assertEquals("My manga source", source.name)
        assertEquals("https://library.example/search?q=two%20words", MangaWorkshopSource.searchUrl(source, "two words"))
    }

    @Test fun preservesDomPageOrderWithoutNumericSorting() {
        val result = MangaWorkshopSource.preview(raw, search, toc, pages)
        assertEquals(listOf("Manga A", "Manga B"), result.works.map { it.title })
        assertEquals(2, result.chapters.size)
        assertEquals(listOf("https://library.example/images/002.jpg", "https://library.example/images/001.jpg",
            "https://library.example/images/003.png"), result.pages)
    }

    @Test fun supportsExplicitLazyImageAttributes() {
        val draft = raw.replace("\"attribute\": \"src\"", "\"attribute\": \"data-src\"")
        val html = pages.replace("src=", "data-src=")
        assertEquals(3, MangaWorkshopSource.preview(draft, search, toc, html).pages.size)
    }

    @Test fun rejectsWrongSchemaAndUnsupportedSelectors() {
        for (draft in listOf(raw.replace("\"schemaVersion\": 1", "\"schemaVersion\": 2"),
            raw.replace("\"media\": \"manga\"", "\"media\": \"novel\""),
            raw.replace(".reader img", "img:matches(x)"),
            raw.replace(".reader img", "@js:script"),
            raw.replace("https://library.example", "http://library.example"))) {
            assertTrue(runCatching { MangaWorkshopSource.parse(draft) }.isFailure)
        }
    }

    @Test fun rejectsCrossOriginAndDuplicatePageLinks() {
        for (html in listOf(pages.replace("/images/001.jpg", "https://other.example/image.jpg"),
            pages.replace("/images/001.jpg", "/images/002.jpg"),
            pages.replace("/images/001.jpg", "data:image/png;base64,AA"),
            pages.replace("/images/001.jpg", "http://library.example/image.jpg"))) {
            assertTrue(runCatching { MangaWorkshopSource.preview(raw, search, toc, html) }.isFailure)
        }
    }

    @Test fun rejectsAmbiguousRowsAndOversizedSamples() {
        assertTrue(runCatching { MangaWorkshopSource.preview(raw, search.replace("Manga A</a>",
            "Manga A</a><a href='/other'>Other</a>"), toc, pages) }.isFailure)
        assertTrue(runCatching { MangaWorkshopSource.preview(raw, search, toc,
            "<div class='reader'>" + "<img src='/image'>".repeat(201) + "</div>") }.isFailure)
        assertTrue(runCatching { MangaWorkshopSource.preview(raw, search, toc,
            "x".repeat(SourceWorkshop.MAX_SAMPLE_CHARS + 1)) }.isFailure)
    }
}
