package org.koitharu.kotatsu.legado

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class LegadoIllustrationHtmlTest {
    private val origin = "https://example.com"
    private val page = "$origin/book/chapter.html"

    @Test fun preservesOrderAndResolvesLazyImages() {
        val html = """<p>第一段</p><img src="placeholder.gif" data-src="../images/one.jpg" onerror="bad()"><p>第二段</p><img src="/images/two.png">"""
        val body = Jsoup.parseBodyFragment(LegadoIllustrationHtml.sanitize(html, page, origin)).body()
        assertEquals(listOf("p", "img", "p", "img"), body.children().map { it.tagName() })
        assertEquals(listOf("$origin/images/one.jpg", "$origin/images/two.png"), body.select("img").map { it.attr("src") })
        assertFalse(body.html().contains("onerror"))
        assertFalse(body.html().contains("data-src"))
    }

    @Test fun rejectsForeignAndActiveSchemes() {
        val html = """<img src="https://other.example/a.png"><img src="//other.example/b.png"><img src="javascript:alert(1)"><img src="data:image/png;base64,AAAA"><img src="file:///tmp/a.png"><img src="/ok.jpg"><script>alert(1)</script><svg><image href="/bad.jpg"/></svg>"""
        val body = Jsoup.parseBodyFragment(LegadoIllustrationHtml.sanitize(html, page, origin)).body()
        assertEquals(listOf("$origin/ok.jpg"), body.select("img").map { it.attr("src") })
        assertFalse(body.html().contains("alert"))
        assertFalse(body.html().contains("svg"))
    }

    @Test fun capsImagesWithoutDroppingText() {
        val html = (1..45).joinToString("") { "<img src='/images/$it.jpg'>" } + "<p>尾声</p>"
        val body = Jsoup.parseBodyFragment(LegadoIllustrationHtml.sanitize(html, page, origin)).body()
        assertEquals(40, body.select("img").size)
        assertEquals("尾声", body.select("p").text())
    }

    @Test fun chapterParserOptInKeepsImageOnlyChapters() {
        val json = """{"bookSourceName":"Fixture","bookSourceUrl":"https://example.com","searchUrl":"/search?q={{key}}","ruleSearch":{"bookList":"@css:.book","name":"@css:h2@text","bookUrl":"@css:a@href"},"ruleToc":{"chapterList":"@css:.chapter","chapterName":"@css:a@text","chapterUrl":"@css:a@href"},"ruleContent":{"content":"@css:#content@html"}}"""
        val reader = LegadoCssReader(LegadoSourcePreflight.inspect(json).single())
        val html = """<div id="content"><img src="/images/cover.jpg"></div>"""
        val result = reader.chapterHtml(html, page, preserveIllustrations = true)
        assertEquals("$origin/images/cover.jpg", Jsoup.parseBodyFragment(result).select("img").single().attr("src"))
        assertThrows(IllegalArgumentException::class.java) { reader.chapterHtml(html, page) }
    }

    @Test fun defaultTextReaderRemainsTextOnly() {
        val json = """{"bookSourceName":"Fixture","bookSourceUrl":"https://example.com","searchUrl":"/search?q={{key}}","ruleSearch":{"bookList":"@css:.book","name":"@css:h2@text","bookUrl":"@css:a@href"},"ruleToc":{"chapterList":"@css:.chapter","chapterName":"@css:a@text","chapterUrl":"@css:a@href"},"ruleContent":{"content":"@css:#content@html"}}"""
        val reader = LegadoCssReader(LegadoSourcePreflight.inspect(json).single())
        val result = reader.chapterHtml("""<div id="content"><p>正文</p><img src="/a.jpg"></div>""", page)
        assertEquals("正文", Jsoup.parseBodyFragment(result).text())
        assertTrue(Jsoup.parseBodyFragment(result).select("img").isEmpty())
    }
}
