package org.koitharu.kotatsu.comic.source.adapter.customjson

import org.junit.Assert.*
import org.junit.Test
import org.koitharu.kotatsu.legado.LegadoUrl
import org.koitharu.kotatsu.legado.MangaJsonResponse

class MangaGroupedChapterTest {
    private val base = LegadoUrl.parse("https://library.example/")
    private val endpoint = LegadoUrl.parse("https://library.example/book")
    private val rules = MangaJsonResponse.ListRules("data.groups", "title", "url", groupRows = "entries")
    private val fixture = """
        {"data":{"groups":[
          {"label":"Second","entries":[{"title":"4","url":"/4"},{"title":"3","url":"/3"}]},
          {"label":"First","entries":[{"title":"2","url":"/2"},{"title":"1","url":"/1"}]}
        ]}}
    """.trimIndent()

    @Test fun flattensGroupsAndPreservesDeclaredOrderByDefault() {
        val items = MangaJsonResponse.items(base, endpoint, fixture, rules)
        assertEquals(listOf("4", "3", "2", "1"), items.map { it.title })
    }

    @Test fun explicitReversalOfGroupsAndMembers() {
        val items = MangaJsonResponse.items(base, endpoint, fixture,
            rules.copy(reverseGroups = true, reverseItems = true))
        assertEquals(listOf("1", "2", "3", "4"), items.map { it.title })
        assertEquals(listOf("https://library.example/1", "https://library.example/2",
            "https://library.example/3", "https://library.example/4"), items.map { it.url })
    }

    @Test fun rejectsDuplicatesAcrossGroupsAndTotalOverflow() {
        assertTrue(runCatching {
            MangaJsonResponse.items(base, endpoint, fixture.replace("\"/1\"", "\"/4\""), rules)
        }.isFailure)
        val members = (1..101).joinToString(",") { """{"title":"$it","url":"/$it"}""" }
        val huge = """{"data":{"groups":[{"entries":[$members]},{"entries":[$members]}]}}"""
        assertTrue(runCatching { MangaJsonResponse.items(base, endpoint, huge, rules) }.isFailure)
    }

    @Test fun rejectsWrongGroupTypeAndUnexpectedReverseFlag() {
        assertTrue(runCatching {
            MangaJsonResponse.items(base, endpoint, """{"data":{"groups":[{"entries":{}}]}}""", rules)
        }.isFailure)
        assertTrue(runCatching { MangaJsonResponse.validate(rules.copy(groupRows = null, reverseGroups = true)) }.isFailure)
        assertTrue(runCatching { MangaJsonResponse.validate(rules.copy(groupRows = "$..entries")) }.isFailure)
    }

    @Test fun groupedConfigRemainsDeclarativeAndHtmlDoesNotAcceptGrouping() {
        val raw = """
            {"schemaVersion":1,"media":"manga-json","name":"Fixture",
             "baseUrl":"https://library.example/","searchEndpoint":"/search","searchParameter":"q",
             "search":{"rows":"items","title":"title","link":"url"},
             "chapters":{"rows":"data.groups","groupRows":"entries","title":"title","link":"url",
                         "reverseGroups":true,"reverseItems":true},
             "pages":{"rows":"pages"}}
        """.trimIndent()
        val config = MangaJsonConfig.parse(raw)
        assertEquals(rules.copy(reverseGroups = true, reverseItems = true), config.chapters.rules())
        assertTrue(runCatching { MangaJsonConfig.parse(raw.replace("\"groupRows\"", "\"format\":\"html\",\"groupRows\"")) }.isFailure)
    }
}
