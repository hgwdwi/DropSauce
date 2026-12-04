package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Test

class WorkshopJsonAnalyzerTest {
    @Test fun nestedRowsAndCommonFieldsProduceMapping() {
        val result = WorkshopJsonAnalyzer.analyze("""
            {"data":{"books":[
              {"name":"First","id":12,"target":{"url":"/books/12"},"onlyFirst":"x"},
              {"name":"Second","id":13,"target":{"url":"/books/13"}}
            ]}}
        """.trimIndent())
        val c = result.arrays.single()
        assertEquals("data.books", c.rows)
        assertEquals(2, c.count)
        assertEquals(listOf("name"), c.titleFields)
        assertTrue("id" in c.idFields)
        assertEquals(listOf("target.url"), c.linkFields)
        assertEquals("""{"rows":"data.books","title":"name","link":"target.url"}""", c.listDraft())
        assertFalse(result.json().contains("First"))
        assertFalse(result.json().contains("/books/"))
    }

    @Test fun rootScalarPagesAndRootBody() {
        val pages = WorkshopJsonAnalyzer.analyze("""["/image/a.png","https://cdn.example/b.png"]""").arrays.single()
        assertTrue(pages.scalarLinks)
        assertEquals("""{"rows":"$"}""", pages.pageDraft())
        assertNull(pages.listDraft())
        val body = WorkshopJsonAnalyzer.analyze("""{"data":{"body":"${"a".repeat(100)}"}}""")
        assertEquals(listOf("data.body"), body.bodyFields)
    }

    @Test fun identifiersRequireManualEndpointAndMixedFieldsAreExcluded() {
        val c = WorkshopJsonAnalyzer.analyze("""{"items":[{"title":"One","id":1,"url":"/a"},{"title":"Two","id":2,"url":false}]}""").arrays.single()
        assertEquals(listOf("id"), c.idFields.filter { it == "id" })
        assertTrue(c.linkFields.isEmpty())
        assertNull(c.listDraft())
        assertNull(c.pageDraft())
    }

    @Test fun invalidPathsAndOversizedArraysAreNotSuggested() {
        assertTrue(WorkshopJsonAnalyzer.analyze("""{"bad.key":[{"name":"A","url":"/a"}]}""").arrays.isEmpty())
        val rows = List(MangaWorkshopSource.MAX_PAGES + 1) { "\"/a\"" }.joinToString(",", "[", "]")
        assertTrue(WorkshopJsonAnalyzer.analyze(rows).arrays.isEmpty())
    }

    @Test fun rejectsMalformedAndOversizedOrDeepSamples() {
        for (bad in listOf("{", " ".repeat(WorkshopJsonAnalyzer.MAX_SAMPLE + 1),
            "[".repeat(25) + "0" + "]".repeat(25))) {
            assertTrue(runCatching { WorkshopJsonAnalyzer.analyze(bad) }.isFailure)
        }
    }
}
