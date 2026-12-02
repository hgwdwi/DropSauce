package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Test

class MangaWorkshopOnlineTest {
    private val source = MangaWorkshopSource.parse(MangaWorkshopSource.template.replace("example.invalid", "library.example"))
    private val chapter = "https://library.example/book/chapters/1"

    @Test fun resolvesRelativePagesAgainstActualChapter() {
        val html = """<div class="reader"><img src="images/2.jpg"><img src="../1.jpg"></div>"""
        assertEquals(listOf("https://library.example/book/chapters/images/2.jpg",
            "https://library.example/book/1.jpg"), MangaWorkshopSource.imagePages(source, html, chapter))
    }

    @Test fun cdnPermissionIsExactAndImagesOnly() {
        val cdn = MangaWorkshopSource.cdnOrigin("https://cdn.example/")
        val html = """<div class="reader"><img src="https://cdn.example/1.jpg"><img src="/2.jpg"></div>"""
        assertTrue(runCatching { MangaWorkshopSource.imagePages(source, html, chapter) }.isFailure)
        assertEquals(2, MangaWorkshopSource.imagePages(source, html, chapter, cdn).size)
        assertTrue(runCatching { MangaWorkshopSource.imagePages(source,
            html.replace("cdn.example", "other.cdn.example"), chapter, cdn) }.isFailure)
        assertTrue(runCatching { MangaWorkshopOnline.chapterUrl(source, "https://cdn.example/chapter") }.isFailure)
        assertTrue(runCatching { MangaWorkshopSource.chapterItems(source,
            """<div class="chapter"><a href="https://cdn.example/chapter">Chapter</a></div>""", chapter) }.isFailure)
    }

    @Test fun rejectsUnsafeCdnConfiguration() {
        assertNull(MangaWorkshopSource.cdnOrigin(""))
        for (url in listOf("http://cdn.example", "https://cdn.example/path", "https://cdn.example/?q=1",
            "https://cdn.example/#x", "https://user:pass@cdn.example")) {
            assertTrue(runCatching { MangaWorkshopSource.cdnOrigin(url) }.isFailure)
        }
    }

    @Test fun refusesNonOriginOrPlaceholderChapterRequests() {
        assertEquals(chapter, MangaWorkshopOnline.chapterUrl(source, chapter).toString())
        for (url in listOf("http://library.example/chapter", "https://other.example/chapter",
            "$chapter#x")) {
            assertTrue(runCatching { MangaWorkshopOnline.chapterUrl(source, url) }.isFailure)
        }
        val placeholder = MangaWorkshopSource.parse(MangaWorkshopSource.template)
        assertTrue(runCatching { MangaWorkshopOnline.chapterUrl(placeholder, "https://example.invalid/chapter") }.isFailure)
    }

    @Test fun searchPagePlaceholderIsNumericAndSameOrigin() {
        val pagedRaw = MangaWorkshopSource.template
            .replace("example.invalid", "library.example")
            .replace("/search?q={{key}}", "/search?q={{key}}&page={{page}}")
        val paged = MangaWorkshopSource.parse(pagedRaw)

        assertTrue(MangaWorkshopSource.supportsSearchPagination(paged))
        assertEquals(
            "https://library.example/search?q=one%20piece&page=3",
            MangaWorkshopSource.searchUrl(paged, "one piece", 3),
        )
        assertTrue(runCatching { MangaWorkshopSource.searchUrl(paged, "one", 0) }.isFailure)
        assertTrue(runCatching { MangaWorkshopSource.searchUrl(paged, "one", 1001) }.isFailure)
        assertTrue(runCatching {
            MangaWorkshopSource.parse(pagedRaw.replace("{{page}}", "{{page}}&x={{page}}"))
        }.isFailure)
    }

    @Test fun emptySearchHtmlProducesAnEmptyFinalPage() {
        assertTrue(
            MangaWorkshopSource.searchItems(
                source,
                "<html><body><main></main></body></html>",
                "https://library.example/search?q=empty",
            ).isEmpty(),
        )
    }

    @Test fun preservesSearchAndChapterNavigationScope() {
        val html = """<div class="book"><a href="book/2">Second</a></div>"""
        val search = "https://library.example/catalog/search?q=test"
        val books = MangaWorkshopSource.searchItems(source, html, search)
        assertEquals("https://library.example/catalog/book/2", books.single().url)
        val chapters = MangaWorkshopSource.chapterItems(source,
            """<div class="chapter"><a href="chapter/3">Third</a></div>""", books.single().url)
        assertEquals("https://library.example/catalog/book/chapter/3", chapters.single().url)
    }
}
