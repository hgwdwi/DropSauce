package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Test

class WorkshopLiveSamplesTest {
    private val form = WorkshopForm(url = "https://library.example/", author = "")
    private val path = WorkshopLiveSamples.plan(form, "two words",
        "https://library.example/book/2", "https://library.example/chapter/2")
    private val search = """<div class="book"><a href="/book/1">First</a></div>
        <div class="book"><a href="/book/2">Selected</a></div>"""
    private val toc = """<div class="chapter"><a href="/chapter/1">First</a></div>
        <div class="chapter"><a href="/chapter/2">Selected chapter</a></div>"""
    private val body = """<div id="content"><p>A sufficiently long chapter of readable fixture text for the test.</p></div>"""

    @Test fun planUsesRealEncodedSearchKeyword() {
        assertEquals("https://library.example/search?q=two%20words", path.search)
        assertEquals("https://library.example/book/2", path.toc)
    }

    @Test fun rejectsCrossOriginFragmentAndRepeatedPages() {
        for (url in listOf("https://other.example/book", "http://library.example/book",
            "https://library.example/book#fragment", path.chapter)) {
            assertTrue(runCatching { WorkshopLiveSamples.plan(form, "test", url, path.chapter) }.isFailure)
        }
    }

    @Test fun selectedBookAndChapterNeedNotBeFirst() {
        val result = SourceWorkshop.test(form.json(), search, toc, body, path)
        assertEquals("Selected", result.title)
        assertEquals(2, result.books)
        assertEquals(2, result.chapters)
    }

    @Test fun mismatchedUrlChainCannotPass() {
        for (bad in listOf(path.copy(toc = "https://library.example/book/3"),
            path.copy(chapter = "https://library.example/chapter/3"),
            path.copy(query = "different"))) {
            assertTrue(runCatching { SourceWorkshop.test(form.json(), search, toc, body, bad) }.isFailure)
        }
    }

    @Test fun deterministicProposalIsVerifiedAgainstLivePath() {
        val candidates = WorkshopAiProtocol.Candidates(
            WorkshopHtmlAnalyzer.lists(search, path.search),
            WorkshopHtmlAnalyzer.lists(toc, path.toc),
            WorkshopHtmlAnalyzer.content(body))
        val result = WorkshopLiveSamples.suggest(form, WorkshopLiveSamples.Samples(path, search, toc, body), candidates)
        assertNotNull(result)
        assertEquals("Selected", result?.result?.title)
    }
}
