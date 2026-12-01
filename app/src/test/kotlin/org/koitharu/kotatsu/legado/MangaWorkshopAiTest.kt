package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class MangaWorkshopAiTest {
    private val form = MangaWorkshopForm(baseUrl = "https://library.example/")
    private val search = """<div id="works"><div class="book"><a href="/book/1">Private work A</a></div>
        <div class="book"><a href="/book/2">Private work B</a></div></div>"""
    private val toc = """<div id="toc"><div class="chapter"><a href="/chapter/1">Private chapter A</a></div>
        <div class="chapter"><a href="/chapter/2">Private chapter B</a></div></div>"""
    private val pages = """<img src="/logo.png"><div class="reader"><img data-src="/secret/2.jpg">
        <img data-src="/secret/1.jpg"></div>"""

    @Test fun roundTripPreservesTemplateAndRejectsUnsupportedFields() {
        assertEquals(Json.parseToJsonElement(MangaWorkshopSource.template),
            Json.parseToJsonElement(MangaWorkshopForm().json()))
        assertEquals(form, MangaWorkshopForm.fromJson(form.json()))
        assertTrue(runCatching { MangaWorkshopForm.fromJson(form.json().replace(
            "\"media\": \"manga\"", "\"media\": \"novel\"")) }.isFailure)
    }

    @Test fun discoversLazyImagesAndPreservesPageOrder() {
        val candidates = MangaWorkshopAi.analyze(form, search, toc, pages, null)
        assertTrue(candidates.pages.any { it.attribute == "data-src" && it.count == 2 })
        val proposal = requireNotNull(MangaWorkshopAi.suggest(candidates, form, search, toc, pages, null))
        assertEquals(listOf("https://library.example/secret/2.jpg", "https://library.example/secret/1.jpg"),
            proposal.preview.pages)
        assertEquals(form.baseUrl, proposal.form.baseUrl)
        assertEquals(form.searchUrl, proposal.form.searchUrl)
    }

    @Test fun candidatePayloadDoesNotIncludeUrlsOrTitles() {
        val candidates = MangaWorkshopAi.analyze(form, search, toc, pages, null)
        val request = MangaWorkshopAi.request(candidates)
        assertFalse(request.contains("Private"))
        assertFalse(request.contains("/secret/"))
        assertFalse(request.contains("library.example"))
        assertTrue(WorkshopAiTransport.payload("model", MangaWorkshopAi.PROMPT, request).contains("pages"))
    }

    @Test fun rejectsExtraDuplicateOrOutOfRangeModelIds() {
        val candidates = MangaWorkshopAi.analyze(form, search, toc, pages, null)
        for (response in listOf(
            """{"search":0,"toc":0,"pages":100}""",
            """{"search":0,"search":0,"pages":0}""",
            """{"search":0,"toc":0,"pages":"0"}""",
            """{"search":0,"toc":0,"pages":0,"baseUrl":"https://other.example"}""",
            "null"
        )) assertTrue(runCatching {
            MangaWorkshopAi.verify(response, candidates, form, search, toc, pages, null)
        }.isFailure)
    }

    @Test fun explicitCdnRequiredAndRevocationInvalidatesProposal() {
        val external = pages.replace("/secret/", "https://cdn.example/secret/")
        val cdn = MangaWorkshopSource.cdnOrigin("https://cdn.example/")
        val candidates = MangaWorkshopAi.analyze(form, search, toc, external, cdn)
        val index = candidates.pages.indexOfFirst { it.attribute == "data-src" && it.count == 2 }
        assertTrue(index >= 0)
        val response = """{"search":0,"toc":0,"pages":$index}"""
        assertEquals(2, MangaWorkshopAi.verify(response, candidates, form, search, toc, external, cdn).preview.pages.size)
        assertTrue(runCatching { MangaWorkshopAi.verify(response, candidates, form, search, toc, external, null) }.isFailure)
    }
}
