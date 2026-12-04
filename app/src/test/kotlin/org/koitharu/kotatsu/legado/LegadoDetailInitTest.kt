package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Test

class LegadoDetailInitTest {
    private fun source(init: String): String = """
        {
          "bookSourceName":"Fixture",
          "bookSourceUrl":"https://example.com",
          "searchUrl":"/search?q={{key}}",
          "ruleSearch":{"bookList":"@css:.book","name":"@css:h2@text","bookUrl":"@css:a@href"},
          "ruleBookInfo":{"init":$init,"name":"@css:h1@text","author":"@css:.author@text","tocUrl":"@css:a@href"},
          "ruleToc":{"chapterList":"@css:.chapter","chapterName":"@css:a@text","chapterUrl":"@css:a@href"},
          "ruleContent":{"content":"@css:#content@html"}
        }
    """.trimIndent()

    @Test fun staticInitScopesMetadataAndDirectoryUrlToSelectedContainer() {
        val inspection = LegadoSourcePreflight.inspect(source("\"id.novel_contents\"")).single()
        assertTrue(inspection.issues.toString(), inspection.supportedSubset)
        assertFalse("ruleBookInfo.init" in inspection.inactiveFeatures)
        var networkCalls = 0
        val reader = LegadoCssReader(inspection) { _, _ -> networkCalls++; error("Unexpected AJAX") }
        val book = LegadoCssReader.Book("Search result", "https://example.com/book")
        val html = """
            <h1>Wrong title</h1><a href="/wrong">Wrong</a>
            <div id="novel_contents">
                <h1>Correct title</h1><span class="author">Author</span><a href="/toc">Directory</a>
            </div>
        """.trimIndent()
        val details = reader.details(book, html, book.url)
        assertEquals("Correct title", details.book.title)
        assertEquals("Author", details.book.author)
        assertEquals("https://example.com/toc", details.tocUrl)
        assertEquals(0, networkCalls)
        val chapters = reader.chapters("<div class='chapter'><a href='/chapter'>Chapter</a></div>", details.tocUrl)
        assertEquals("Chapter", chapters.single().title)
        assertTrue(reader.chapterHtml("<div id='content'>Readable</div>", chapters.single().url).contains("Readable"))
    }

    @Test fun missingAmbiguousOrNonHtmlContainerFailsInsteadOfFallingBackToWrongBook() {
        val reader = LegadoCssReader(LegadoSourcePreflight.inspect(source("\"id.page\"")).single())
        val book = LegadoCssReader.Book("Search result", "https://example.com/book")
        listOf("<h1>Wrong</h1>", "<div id='page'></div><div id='page'></div>",
            "<div id='PAGE'></div>", """{"page":{"title":"Wrong"}}""").forEach { html ->
            assertTrue(runCatching { reader.details(book, html, book.url) }.isFailure)
        }
    }

    @Test fun scriptsCompositesUnknownJsonInitializationAndNonStringValuesRemainBlocked() {
        listOf("\"@js:java.ajax('/other')\"", "\"id.page@text\"", "\"id.page||id.other\"",
            "\"data\"", "\"id.page.0\"", "true", "{\"id\":\"page\"}").forEach { value ->
            val inspection = LegadoSourcePreflight.inspect(source(value)).single()
            assertFalse(inspection.supportedSubset)
            assertTrue("Unsupported ruleBookInfo.init" in inspection.issues)
        }
    }

    @Test fun selectedContainerDoesNotWaiveSameOriginNavigation() {
        val reader = LegadoCssReader(LegadoSourcePreflight.inspect(source("\"id.page\"")).single())
        val book = LegadoCssReader.Book("Search result", "https://example.com/book")
        val html = "<div id='page'><h1>Title</h1><a href='https://other.example/toc'>Directory</a></div>"
        assertTrue(runCatching { reader.details(book, html, book.url) }.isFailure)
    }
}
