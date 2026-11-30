package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

/** Synthetic end-to-end preflight + extraction fixtures; no network. */
class LegadoCompatibilityBaselineTest {
    private fun source(search: Map<String, String>, toc: Map<String, String>,
                       content: Map<String, String>): LegadoSourcePreflight.Inspection {
        fun rules(fields: Map<String, String>) = JsonObject(fields.mapValues { JsonPrimitive(it.value) })
        return LegadoSourcePreflight.inspect(buildJsonObject {
            put("bookSourceName", "Synthetic")
            put("bookSourceUrl", "https://example.com")
            put("searchUrl", "/search?q={{key}}&page={{page}}")
            put("ruleSearch", rules(search))
            put("ruleToc", rules(toc))
            put("ruleContent", rules(content))
        }.toString()).single()
    }

    @Test fun cssAndXpathSourcePreflightAndExtraction() {
        val s = source(
            mapOf("bookList" to "@css:.book", "name" to "@xpath:.//h2/text()", "bookUrl" to "@xpath:.//a/@href"),
            mapOf("chapterList" to "@css:.chapter", "chapterName" to "@css:a@text", "chapterUrl" to "@css:a@href"),
            mapOf("content" to "@css:#content@html", "nextContentUrl" to "@css:a.next@href"),
        )
        assertTrue(s.issues.toString(), s.supportedSubset)
        val reader = LegadoCssReader(s)
        val book = reader.searchResults("<div class='book'><h2>Title</h2><a href='/book/1'>Read</a></div>",
            "https://example.com/search").single()
        assertEquals("Title", book.title)
        assertEquals("https://example.com/book/1", book.url)
        val chapter = reader.chapters("<div class='chapter'><a href='/chapter/1'>Chapter 1</a></div>", book.url).single()
        assertEquals("Chapter 1", chapter.title)
        val html = "<div id='content'><p>Hello</p><script>bad()</script></div><a class='next' href='/chapter/1?page=2'>Next</a>"
        assertTrue(reader.chapterHtml(html, chapter.url).contains("Hello"))
        assertFalse(reader.chapterHtml(html, chapter.url).contains("bad()"))
        assertEquals(listOf("https://example.com/chapter/1?page=2"), reader.nextContentUrls(html, chapter.url))
    }

    @Test fun jsonSourcePreflightAndExtraction() {
        val s = source(
            mapOf("bookList" to "$.books[*]", "name" to "$.title", "bookUrl" to "$.url", "author" to "$.author"),
            mapOf("chapterList" to "$.chapters[*]", "chapterName" to "$.title", "chapterUrl" to "$.url"),
            mapOf("content" to "$.text", "nextContentUrl" to "$.next"),
        )
        assertTrue(s.issues.toString(), s.supportedSubset)
        val reader = LegadoCssReader(s)
        val book = reader.searchResults("""{"books":[{"title":"Title","url":"/book/1","author":"Author"},{"title":"External","url":"https://other.example/book"}]}""",
            "https://example.com/search").single()
        assertEquals("Author", book.author)
        val chapter = reader.chapters("""{"chapters":[{"title":"One","url":"/chapter/1"}]}""", book.url).single()
        val body = """{"text":"Plain text","next":"/chapter/1?page=2"}"""
        assertTrue(reader.chapterHtml(body, chapter.url).contains("Plain text"))
        assertEquals(listOf("https://example.com/chapter/1?page=2"), reader.nextContentUrls(body, chapter.url))
    }

    @Test fun unsupportedListFilterAndScriptRemainRejected() {
        val toc = mapOf("chapterList" to "@css:.chapter", "chapterName" to "@css:a@text", "chapterUrl" to "@css:a@href")
        val content = mapOf("content" to "@css:#content@html")
        val invalid = source(mapOf("bookList" to "$.books[?(@.active)]", "name" to "$.title", "bookUrl" to "$.url"), toc, content)
        assertFalse(invalid.supportedSubset)
        assertTrue(invalid.issues.contains("Unsupported ruleSearch.bookList"))
        val script = source(mapOf("bookList" to "@css:.book", "name" to "@js:eval('1')", "bookUrl" to "@css:a@href"), toc, content)
        assertFalse(script.supportedSubset)
    }
}
