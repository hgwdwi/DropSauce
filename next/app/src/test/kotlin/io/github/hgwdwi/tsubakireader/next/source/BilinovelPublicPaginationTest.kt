package io.github.hgwdwi.tsubakireader.next.source

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class BilinovelPublicPaginationTest {
    private val base = "https://www.bilinovel.com"
    private val first = "$base/novel/1/123.html"

    private fun page(id: String = "123", next: String = "123_2.html") =
        Jsoup.parse("""<div id="acontent"><p>公开正文</p></div>
            <script>var data = {chapterid:'$id',url_next:'$next'};</script>""")

    @Test fun followsOnlySuccessivePagesWithinTheCurrentChapter() {
        assertEquals("$base/novel/1/123_2.html", BilinovelPublicPagination.nextPage(page(), first, base))
        assertEquals("$base/novel/1/123_3.html",
            BilinovelPublicPagination.nextPage(page(next = "123_3.html"), "$base/novel/1/123_2.html", base))
        assertNull(BilinovelPublicPagination.nextPage(page(next = "124.html"), first, base))
        assertNull(BilinovelPublicPagination.nextPage(page(next = ""), first, base))
    }

    @Test fun rejectsInvalidOrAmbiguousMetadataAndCrossOriginUrls() {
        listOf(
            page(id = "999"),
            page(next = "https://example.test/novel/1/123_2.html"),
            page(next = "http://www.bilinovel.com/novel/1/123_2.html"),
            page(next = "123_3.html"),
            page(next = "../2/123_2.html"),
            page(next = "123_2.html?changed=1"),
            Jsoup.parse("<div id='acontent'>Missing metadata</div>"),
            Jsoup.parse("<script>var a={chapterid:'123',url_next:'123_2.html'};var b={chapterid:'123',url_next:'123_3.html'};</script>")
        ).forEach { document ->
            assertTrue(runCatching { BilinovelPublicPagination.nextPage(document, first, base) }.isFailure)
        }
        assertTrue(runCatching { BilinovelPublicPagination.nextPage(page(), "https://example.test/123.html", base) }.isFailure)
    }

    @Test fun profileRequiresKnownHttpsOriginAndUnsupportedScriptRule() {
        assertTrue(BilinovelPublicPagination.applies(base, "@js: ignored"))
        assertFalse(BilinovelPublicPagination.applies("http://www.bilinovel.com", "@js: ignored"))
        assertFalse(BilinovelPublicPagination.applies("https://www.bilinovel.com.evil.test", "@js: ignored"))
        assertFalse(BilinovelPublicPagination.applies(base, "a.next@href"))
    }
}
