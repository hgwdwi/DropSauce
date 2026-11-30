package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.*
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class LegadoStaticExpansionTest {
    @Test fun cssAtInsideAttributeIsNotAnExtractionDelimiter() {
        val root = Jsoup.parse("<a data-key='a@b'>Title</a>")
        assertEquals(listOf("Title"), LegadoStaticRule.parse("@css:a[data-key='a@b']", false).values(root))
        assertEquals(listOf("Title"), LegadoStaticRule.parse("@css:a[data-key='a@b']@text", false).values(root))
    }

    @Test fun directAndRelativeXpath() {
        val row = Jsoup.parse("<div><a href='/book'>Title</a><span>Other</span></div>").selectFirst("div")!!
        assertEquals(listOf("/book"), LegadoStaticRule.parse("./a/@href", false).values(row))
        val link = row.selectFirst("a")!!
        assertEquals(listOf("/book"), LegadoStaticRule.parse("@xpath:@href", false).values(link))
        assertEquals(listOf("Title"), LegadoStaticRule.parse("@xpath:text()", false).values(link))
        assertTrue(runCatching { LegadoStaticRule.parse("@xpath:@href", true) }.isFailure)
    }

    @Test fun directChildIndicesAreBounded() {
        val root = Jsoup.parse("<div><i>First</i><b>Last</b></div>").selectFirst("div")!!
        assertEquals(listOf("First"), LegadoStaticRule.parse("children.0@text", false).values(root))
        assertEquals(listOf("Last"), LegadoStaticRule.parse("children.-1@text", false).values(root))
        assertTrue(LegadoStaticRule.parse("children.5@text", false).values(root).isEmpty())
        assertTrue(runCatching { LegadoStaticRule.parse("tag.a.999999999999@text", false) }.isFailure)
    }

    private fun source(author: String, cover: String): LegadoSourcePreflight.Inspection =
        LegadoSourcePreflight.inspect(buildJsonObject {
            put("bookSourceName", "Fixture")
            put("bookSourceUrl", "https://example.com")
            put("searchUrl", "/search?q={{key}}")
            putJsonObject("ruleSearch") {
                put("bookList", "@css:.book")
                put("name", "@css:h2@text")
                put("bookUrl", "@css:a@href")
                put("author", author)
                put("coverUrl", cover)
            }
            putJsonObject("ruleToc") {
                put("chapterList", "@css:.chapter")
                put("chapterName", "@css:a@text")
                put("chapterUrl", "@css:a@href")
            }
            putJsonObject("ruleContent") { put("content", "@css:#content@html") }
        }.toString()).single()

    @Test fun validatesAllOptionalBranchesAndNormalizesActualHtmlFallback() {
        val invalid = source("@css:.author@text||@css:img@src", "@css:img@src")
        assertTrue(invalid.issues.contains("Unsupported ruleSearch.author"))
        val valid = source("@css:.absent@text||@css:.author@html", "@css:img@data-src")
        assertTrue(valid.issues.toString(), valid.supportedSubset)
        val book = LegadoCssReader(valid).searchResults(
            "<div class='book'><h2>Title</h2><a href='/book'>Read</a><span class='author'><b>Writer</b></span><img data-src='/cover.png'></div>",
            "https://example.com/search",
        ).single()
        assertEquals("Writer", book.author)
        assertEquals("https://example.com/cover.png", book.coverUrl)
    }
}
