package org.koitharu.kotatsu.legado

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MangaJsonResponseTest {
    private val base = LegadoUrl.parse("https://library.example/")
    private val search = LegadoUrl.parse("https://library.example/api/search")
    private val rules = MangaJsonResponse.ListRules("data.items", "title", "links.detail")

    @Test fun nestedSearchRowsPreserveOrderAndResolveLinks() {
        val raw = """{"data":{"items":[{"title":"One","links":{"detail":"/book/1"}},{"title":"Two","links":{"detail":"https://library.example/book/2"}}]}}"""
        val items = MangaJsonResponse.items(base, search, raw, rules, true)
        assertEquals(listOf("One", "Two"), items.map { it.title })
        assertEquals(listOf("https://library.example/book/1", "https://library.example/book/2"), items.map { it.url })
    }

    @Test fun emptySearchAllowedButEmptyDirectoryRejected() {
        val raw = """{"data":{"items":[]}}"""
        assertTrue(MangaJsonResponse.items(base, search, raw, rules, true).isEmpty())
        assertTrue(runCatching { MangaJsonResponse.items(base, search, raw, rules) }.isFailure)
    }

    @Test fun pageArraysSupportStringsAndExplicitObjectFields() {
        val chapter = LegadoUrl.parse("https://library.example/chapter/1")
        assertEquals(listOf("https://library.example/p/1.png"),
            MangaJsonResponse.pages(base, chapter, """["/p/1.png"]""", MangaJsonResponse.PageRules("$")))
        val cdn = LegadoUrl.parse("https://images.example/")
        val raw = """{"pages":[{"image":{"url":"https://images.example/2.webp"}}]}"""
        assertEquals(listOf("https://images.example/2.webp"),
            MangaJsonResponse.pages(base, chapter, raw, MangaJsonResponse.PageRules("pages", "image.url"), cdn))
        assertTrue(runCatching {
            MangaJsonResponse.pages(base, chapter, raw, MangaJsonResponse.PageRules("pages", "image.url"))
        }.isFailure)
    }

    @Test fun rejectsDuplicateAndCrossOriginLinks() {
        val duplicate = """["/p/1.png","/p/1.png#part"]"""
        val outside = """["https://outside.example/1.png"]"""
        val credentials = """["https://user:password@library.example/1.png"]"""
        for (raw in listOf(duplicate, outside, credentials, """["http://library.example/1.png"]""")) {
            assertTrue(runCatching { MangaJsonResponse.pages(base, search, raw, MangaJsonResponse.PageRules("$")) }.isFailure)
        }
        val raw = """{"data":{"items":[{"title":"One","links":{"detail":"https://outside.example/book"}}]}}"""
        assertTrue(runCatching { MangaJsonResponse.items(base, search, raw, rules) }.isFailure)
    }

    @Test fun rejectsExpressionsMissingFieldsAndWrongValueTypes() {
        val raw = """{"data":{"items":[{"title":1,"links":{"detail":"/book/1"}}]}}"""
        assertTrue(runCatching { MangaJsonResponse.items(base, search, raw, rules) }.isFailure)
        for (rows in listOf("$.data.items[*]", "$..items", "@js:run()", "data.items[0]")) {
            assertTrue(runCatching { MangaJsonResponse.items(base, search, raw, rules.copy(rows = rows)) }.isFailure)
        }
        assertTrue(runCatching {
            MangaJsonResponse.pages(base, search, """{"pages":[{}]}""", MangaJsonResponse.PageRules("pages", "url"))
        }.isFailure)
    }

    @Test fun rejectsUntrustedDocumentOversizedAndDeepResponses() {
        assertTrue(runCatching {
            MangaJsonResponse.pages(base, LegadoUrl.parse("https://outside.example/"), """["/p.png"]""", MangaJsonResponse.PageRules("$"))
        }.isFailure)
        val deep = "[".repeat(33) + "\"/p.png\"" + "]".repeat(33)
        val large = " ".repeat(MangaJsonResponse.MAX_BYTES + 1)
        val tooMany = (1..201).joinToString(",", "[", "]") { "\"/p/$it.png\"" }
        for (raw in listOf(deep, large, tooMany)) {
            assertTrue(runCatching { MangaJsonResponse.pages(base, search, raw, MangaJsonResponse.PageRules("$")) }.isFailure)
        }
    }
}
