package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Test

class NovelApiWizardTest {
    private val form = NovelApiWizard.Form(
        name = "Synthetic novels", base = "https://novels.example/",
        endpoint = "/search", parameter = "q", pageParameter = "page",
        searchRows = "data.books", searchTitle = "title", searchLink = "url",
        tocRows = "chapters", tocTitle = "name", tocLink = "url", body = "body",
    )
    private val search = """{"data":{"books":[{"title":"Novel","url":"/work/1"}]}}"""
    private val directory = """{"chapters":[{"name":"Chapter","url":"/chapter/1"}],"next":"/work/1?page=2"}"""
    private val body = """{"body":"Readable prose.","next":"/chapter/1?page=2"}"""

    @Test fun generatedRulesImportDisabledAndParseAllStages() {
        val source = LegadoSourcePreflight.inspect(form.generate()).single()
        assertTrue(source.supportedSubset)
        assertFalse(source.enabled)
        val result = NovelApiWizard.preview(form, "test", search, "", directory, body)
        assertEquals(1, result.books)
        assertEquals(1, result.chapters)
        assertEquals("Readable prose.", result.text)
        assertEquals(0, result.nextContents)
    }

    @Test fun separateDetailsAndPaginationUseActualReader() {
        val configured = form.copy(detailToc = "toc", detailIntro = "intro", nextToc = "next", nextBody = "next")
        val result = NovelApiWizard.preview(configured, "test", search,
            """{"toc":"/directory/1","intro":"Description"}""", directory, body)
        assertEquals(1, result.nextDirectories)
        assertEquals(1, result.nextContents)
    }

    @Test fun postFormAndSearchPaginationExpandThroughRequestEngine() {
        val source = LegadoSourcePreflight.inspect(form.copy(mode = "form").generate()).single()
        val spec = LegadoRequestRule.search(source.original, "a b", 3)
        assertEquals("POST", spec.method)
        assertEquals("https://novels.example/search", spec.url)
        assertEquals("q=a%20b&page=3", spec.body)
    }

    @Test fun rootArraySearchSupported() {
        val result = NovelApiWizard.preview(form.copy(searchRows = "$"), "test",
            """[{"title":"Novel","url":"/work/1"}]""", "", directory, body)
        assertEquals(1, result.books)
    }

    @Test fun invalidPathsAndCrossOriginLinksFail() {
        assertTrue(runCatching { form.copy(endpoint = "//foreign.example/search").generate() }.isFailure)
        assertTrue(runCatching { form.copy(body = "data..body").generate() }.isFailure)
        assertTrue(runCatching { NovelApiWizard.preview(form, "test",
            """{"data":{"books":[{"title":"Novel","url":"https://foreign.example/work"}]}}""",
            "", directory, body) }.isFailure)
        assertTrue(runCatching { NovelApiWizard.preview(form.copy(detailToc = "toc"),
            "test", search, "", directory, body) }.isFailure)
    }
}
