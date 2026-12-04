package org.koitharu.kotatsu.comic.source.adapter.customjson

import org.junit.Assert.*
import org.junit.Test
import org.koitharu.kotatsu.legado.LegadoUrl
import org.koitharu.kotatsu.legado.MangaJsonResponse
import org.koitharu.kotatsu.legado.MangaWorkshopSource

class MangaAttributeMappingTest {
    private val base = LegadoUrl.parse("https://library.example/")
    private val response = LegadoUrl.parse("https://library.example/search")
    private val htmlRules = MangaWorkshopSource.ListRules(".book", ".title", ".open",
        idAttribute = "data-book-id", idEndpoint = "/api/book", idParameter = "id")
    private val html = """<div class="book"><span class="title">Book</span><button class="open" data-book-id="abc-123">Open</button></div>"""

    @Test fun extractsExplicitDataAttributeWithoutExecutingScripts() {
        val result = MangaWorkshopSource.mixedItems(base, html, response.toString(), htmlRules, true)
        assertEquals("Book", result.single().title)
        assertEquals("https://library.example/api/book?id=abc-123", result.single().url)
    }

    @Test fun rejectsEventAttributesMissingIdsAndForeignEndpoint() {
        for (rule in listOf(htmlRules.copy(idAttribute = "onclick"), htmlRules.copy(idAttribute = "href"),
            htmlRules.copy(idEndpoint = "//outside.example/api"), htmlRules.copy(idParameter = null))) {
            assertTrue(runCatching { MangaWorkshopSource.mixedItems(base, html, response.toString(), rule, true) }.isFailure)
        }
        for (payload in listOf(html.replace("data-book-id", "data-other-id"), html.replace("abc-123", "../x"),
            html.replace("abc-123", "a&amp;b"))) {
            assertTrue(runCatching { MangaWorkshopSource.mixedItems(base, payload, response.toString(), htmlRules, true) }.isFailure)
        }
    }

    @Test fun jsonMapsTwoIndependentFields() {
        val rules = MangaJsonResponse.ListRules("items", "title", "chapterId",
            idEndpoint = "/api/pages?lang=ja", idParameter = "chapter",
            extraIdField = "book.id", extraIdParameter = "book")
        val raw = """{"items":[{"title":"Chapter","chapterId":12,"book":{"id":"series-7"}}]}"""
        assertEquals("https://library.example/api/pages?lang=ja&chapter=12&book=series-7",
            MangaJsonResponse.items(base, response, raw, rules).single().url)
        assertTrue(runCatching { MangaJsonResponse.items(base, response, raw, rules.copy(extraIdParameter = "chapter")) }.isFailure)
        assertTrue(runCatching { MangaJsonResponse.items(base, response, raw, rules.copy(extraIdField = "missing")) }.isFailure)
    }

    @Test fun configAcceptsExplicitHtmlAttributeButNotJsonAttribute() {
        val raw = """
            {"schemaVersion":1,"media":"manga-json","name":"Fixture","baseUrl":"https://library.example/",
             "searchEndpoint":"/search","searchParameter":"q",
             "search":{"format":"html","rows":".book","title":".title","link":".open",
                       "idAttribute":"data-book-id","idEndpoint":"/api/book","idParameter":"id"},
             "chapters":{"rows":"items","title":"title","link":"url"},
             "pages":{"rows":"pages"}}
        """.trimIndent()
        assertEquals(htmlRules, MangaJsonConfig.parse(raw).search.htmlRules())
        assertTrue(runCatching { MangaJsonConfig.parse(raw.replace("\"html\"", "\"json\"")) }.isFailure)
    }
}
