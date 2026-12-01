package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Test

class WorkshopHtmlAnalyzerTest {
    private val origin = "https://library.example/"
    private val search = """
        <div id="results"><article class="book"><a class="title" href="/book/1">Novel A</a></article>
        <article class="book"><a class="title" href="/book/2">Novel B</a></article></div>
    """.trimIndent()
    private val toc = """
        <ul id="toc"><li class="chapter"><a href="/chapter/1">First</a></li>
        <li class="chapter"><a href="/chapter/2">Second</a></li></ul>
    """.trimIndent()
    private val body = """
        <main><div id="content"><p>This is a readable chapter with a long first paragraph.</p>
        <p>The second paragraph is also long enough to detect prose.</p></div></main>
    """.trimIndent()

    @Test fun findsRepeatedListsAndExamples() {
        val candidate = WorkshopHtmlAnalyzer.lists(search, origin).first()
        assertEquals(2, candidate.count)
        assertEquals(listOf("Novel A", "Novel B"), candidate.examples)
        assertTrue(candidate.rows.contains("article"))
    }

    @Test fun rejectsCrossOriginAndDuplicateLinks() {
        assertTrue(WorkshopHtmlAnalyzer.lists(search.replace("/book/2", "https://other.example/book/2"), origin).isEmpty())
        assertTrue(WorkshopHtmlAnalyzer.lists(search.replace("/book/2", "/book/1"), origin).isEmpty())
    }

    @Test fun ignoresNavigationAndScriptMarkup() {
        assertTrue(WorkshopHtmlAnalyzer.lists("<nav>$search</nav>", origin).isEmpty())
        assertTrue(WorkshopHtmlAnalyzer.content("<script>$body</script>").isEmpty())
    }

    @Test fun ranksProseAndAppliesCandidatesToActualReader() {
        val a = WorkshopHtmlAnalyzer.lists(search, origin).first()
        val b = WorkshopHtmlAnalyzer.lists(toc, origin).first()
        val c = WorkshopHtmlAnalyzer.content(body).first()
        assertEquals("#content", c.selector)
        val raw = WorkshopForm(url = origin, bookList = a.rows, bookName = a.title,
            bookUrl = a.link, author = "", chapterList = b.rows, chapterName = b.title,
            chapterUrl = b.link, content = c.selector).json()
        val tested = SourceWorkshop.test(raw, search, toc, body)
        assertEquals(2, tested.books)
        assertEquals(2, tested.chapters)
        assertTrue(tested.preview.contains("readable chapter"))
    }

    @Test fun oversizedAndNonHttpsSamplesAreRejected() {
        assertTrue(runCatching { WorkshopHtmlAnalyzer.content("x".repeat(SourceWorkshop.MAX_SAMPLE_CHARS + 1)) }.isFailure)
        assertTrue(runCatching { WorkshopHtmlAnalyzer.lists(search, "http://library.example") }.isFailure)
        assertTrue(runCatching { WorkshopHtmlAnalyzer.content("<i></i>".repeat(4100)) }.isFailure)
    }
}
