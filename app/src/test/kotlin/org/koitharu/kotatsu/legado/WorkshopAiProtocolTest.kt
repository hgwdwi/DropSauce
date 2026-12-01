package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Test

class WorkshopAiProtocolTest {
    private val form = WorkshopForm(url = "https://library.example/", author = "")
    private val search = """<div class="book"><a href="/book">Private title</a></div>"""
    private val toc = """<div class="chapter"><a href="/chapter">Private chapter</a></div>"""
    private val body = """<div id="content"><p>Private prose sample.</p></div>"""
    private val candidates = WorkshopAiProtocol.Candidates(
        listOf(WorkshopHtmlAnalyzer.ListCandidate(".book", "a", "a", 1, listOf("Private title"))),
        listOf(WorkshopHtmlAnalyzer.ListCandidate(".chapter", "a", "a", 1, listOf("Private chapter"))),
        listOf(WorkshopHtmlAnalyzer.ContentCandidate("#content", 21, 1, "Private prose sample."))
    )
    private val valid = """{"search":0,"toc":0,"content":0}"""

    @Test fun requestContainsOnlyCandidateStructure() {
        val request = WorkshopAiProtocol.request(candidates)
        assertTrue(request.contains(".book"))
        assertTrue(request.contains("#content"))
        assertFalse(request.contains("Private"))
        assertFalse(request.contains("library.example"))
    }

    @Test fun verifiedProposalPreservesOriginalEndpointAndTemplate() {
        val original = form.copy(bookList = ".wrong", content = ".wrong")
        val proposal = WorkshopAiProtocol.verify(valid, candidates, original, search, toc, body)
        assertEquals(form.url, proposal.form.url)
        assertEquals(form.searchUrl, proposal.form.searchUrl)
        assertEquals(".book", proposal.form.bookList)
        assertEquals("#content", proposal.form.content)
        assertEquals("Private title", proposal.result.title)
        assertEquals("Private prose sample.", proposal.result.preview)
    }

    @Test fun rejectsUnknownDuplicateStringOrExtraFields() {
        for (response in listOf(
            """{"search":1,"toc":0,"content":0}""",
            """{"search":0,"search":0,"toc":0}""",
            """{"search":"0","toc":0,"content":0}""",
            """{"search":0,"toc":0,"content":0,"url":"https://other.example"}""",
            """{"search":0,"toc":0,"content":0.0}""",
            "null", "invalid", "x".repeat(1025)
        )) {
            assertTrue(response, runCatching {
                WorkshopAiProtocol.verify(response, candidates, form, search, toc, body)
            }.isFailure)
        }
    }

    @Test fun validIdsStillRequireActualParsingSuccess() {
        assertTrue(runCatching {
            WorkshopAiProtocol.verify(valid, candidates, form, search, toc, "<div>Unmatched</div>")
        }.isFailure)
        assertTrue(runCatching {
            WorkshopAiProtocol.verify(valid, candidates, form,
                search.replace("/book", "https://other.example/book"), toc, body)
        }.isFailure)
    }

    @Test fun rejectsEmptyOrOversizedCandidateSets() {
        assertTrue(runCatching { candidates.copy(search = emptyList()) }.isFailure)
        assertTrue(runCatching { candidates.copy(content = List(9) { candidates.content.first() }) }.isFailure)
    }
}
