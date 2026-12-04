package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Test

class LegadoDetailRenamePolicyTest {
    private fun source(permission: String?): String {
        val field = permission?.let { "\"canReName\":$it," }.orEmpty()
        return """
            {
              "bookSourceName":"Fixture",
              "bookSourceUrl":"https://example.com",
              "searchUrl":"/search?q={{key}}",
              "ruleSearch":{"bookList":"@css:.book","name":"@css:h2@text","bookUrl":"@css:a@href"},
              "ruleBookInfo":{$field"name":"@css:h1@text","author":"@css:.author@text","tocUrl":"@css:a@href"},
              "ruleToc":{"chapterList":"@css:.chapter","chapterName":"@css:a@text","chapterUrl":"@css:a@href"},
              "ruleContent":{"content":"@css:#content@html"}
            }
        """.trimIndent()
    }

    private val book = LegadoCssReader.Book("Original title", "https://example.com/book", "Original author")
    private val html = "<h1>Updated title</h1><span class='author'>Updated author</span><a href='/toc'>TOC</a>"

    private fun reader(permission: String?): LegadoCssReader {
        val inspection = LegadoSourcePreflight.inspect(source(permission)).single()
        assertTrue(inspection.issues.toString(), inspection.supportedSubset)
        return LegadoCssReader(inspection)
    }

    @Test fun explicitPermissionAndLegacyDefaultAllowTitleAndAuthorRefresh() {
        listOf(null, "null", "\"\"", "\"1\"", "\"true\"", "true", "1").forEach { value ->
            val result = reader(value).details(book, html, book.url)
            assertEquals("Updated title", result.book.title)
            assertEquals("Updated author", result.book.author)
            assertEquals(book.url, result.book.url)
            assertEquals("https://example.com/toc", result.tocUrl)
        }
    }

    @Test fun explicitFalsePreservesIdentityButCanFillMissingMetadata() {
        listOf("\"0\"", "\"false\"", "false", "0").forEach { value ->
            val reader = reader(value)
            val result = reader.details(book, html, book.url)
            assertEquals(book.title, result.book.title)
            assertEquals(book.author, result.book.author)
            assertEquals("https://example.com/toc", result.tocUrl)
            val missing = reader.details(book.copy(title = "", author = null), html, book.url)
            assertEquals("Updated title", missing.book.title)
            assertEquals("Updated author", missing.book.author)
        }
    }

    @Test fun missingDetailTextDoesNotEraseIdentity() {
        val result = reader("\"1\"").details(book, "<h1> </h1><a href='/toc'>TOC</a>", book.url)
        assertEquals(book.title, result.book.title)
        assertEquals(book.author, result.book.author)
    }

    @Test fun nonLiteralPermissionRemainsBlocked() {
        listOf("\"@js:java.ajax('/other')\"", "\"1+1\"", "\"yes\"", "2", "1.0", "{}", "[]").forEach { value ->
            val result = LegadoSourcePreflight.inspect(source(value)).single()
            assertFalse(result.supportedSubset)
            assertTrue("Unsupported ruleBookInfo.canReName" in result.issues)
        }
    }

    @Test fun permissionDoesNotWaiveLoginOrOriginRestrictions() {
        val restricted = source("\"1\"").replace("\"bookSourceName\":", "\"loginUrl\":\"@js:neverExecute()\",\"bookSourceName\":")
        assertFalse(LegadoSourcePreflight.inspect(restricted).single().supportedSubset)
        val foreign = html.replace("href='/toc'", "href='https://other.example/toc'")
        assertTrue(runCatching { reader("\"1\"").details(book, foreign, book.url) }.isFailure)
    }
}
