package org.koitharu.kotatsu.comic.source.adapter.customjson

import org.junit.Assert.*
import org.junit.Test
import org.koitharu.kotatsu.legado.LegadoUrl
import org.koitharu.kotatsu.legado.MangaJsonResponse

class MangaIdMappingTest {
    private val base = LegadoUrl.parse("https://library.example/")
    private val response = LegadoUrl.parse("https://library.example/search")
    private val rules = MangaJsonResponse.ListRules("items", "title", "id",
        idEndpoint = "/api/book?lang=ja", idParameter = "bookId")

    @Test fun mapsStringAndIntegerIdsToFixedEndpoint() {
        val raw = """{"items":[{"title":"One","id":"abc-1"},{"title":"Two","id":123}]}"""
        val items = MangaJsonResponse.items(base, response, raw, rules)
        assertEquals(listOf("https://library.example/api/book?lang=ja&bookId=abc-1",
            "https://library.example/api/book?lang=ja&bookId=123"), items.map { it.url })
    }

    @Test fun rejectsUntrustedEndpointsAndDuplicateParameters() {
        for (endpoint in listOf("//outside.example/api", "https://outside.example/api",
            "/api#part", "/api?bookId=old", "/api/{id}", "/api\\other")) {
            assertTrue(runCatching {
                MangaJsonResponse.validateEndpoint(base, rules.copy(idEndpoint = endpoint))
            }.isFailure)
        }
        assertTrue(runCatching { MangaJsonResponse.validateEndpoint(base, rules.copy(idParameter = null)) }.isFailure)
    }

    @Test fun rejectsNonIdentifiersAndAmbiguousValues() {
        for (id in listOf("\"../x\"", "\"a&b\"", "\"https://outside.example/\"", "\"%2f\"",
            "true", "null", "1.5", "{}", "[]", "\"\"")) {
            val raw = """{"items":[{"title":"One","id":$id}]}"""
            assertTrue(runCatching { MangaJsonResponse.items(base, response, raw, rules) }.isFailure)
        }
    }

    @Test fun duplicateMappedIdsAreRejected() {
        val raw = """{"items":[{"title":"One","id":"123"},{"title":"Two","id":123}]}"""
        assertTrue(runCatching { MangaJsonResponse.items(base, response, raw, rules) }.isFailure)
    }

    @Test fun existingDirectLinksUnchanged() {
        val raw = """{"items":[{"title":"One","id":"/book/1"}]}"""
        val items = MangaJsonResponse.items(base, response, raw, rules.copy(idEndpoint = null, idParameter = null))
        assertEquals("https://library.example/book/1", items.single().url)
    }
}
