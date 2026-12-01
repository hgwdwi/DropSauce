package org.koitharu.kotatsu.opds

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream

class OpdsCatalogTest {
    private val base = "https://library.example/opds/root"
    private fun feed(body: String) = """<feed xmlns="http://www.w3.org/2005/Atom"><title>Library</title>$body</feed>"""

    @Test
    fun parsesBooksAndNavigation() {
        val page = OpdsCatalog.parse(feed("""
            <entry><title>小说</title><author><name>Author</name></author>
            <link rel="http://opds-spec.org/acquisition/open-access" href="/book.epub" type="application/epub+zip"/></entry>
            <entry><title>Comics</title><link rel="subsection" href="comics" type="application/atom+xml;profile=opds-catalog"/></entry>
            <link rel="next" href="?page=2" type="application/atom+xml"/>
        """), base)
        assertEquals("Library", page.title)
        assertEquals("Author", page.entries.first().author)
        assertEquals("https://library.example/book.epub", page.entries.first().acquisitions.single().url)
        assertEquals("https://library.example/opds/comics", page.entries.last().navigation?.url)
        assertEquals("https://library.example/opds/root?page=2", page.next?.url)
    }

    @Test
    fun rejectsUnsafeLinksAndCrossOriginNavigation() {
        val page = OpdsCatalog.parse(feed("""
            <entry><title>Unsafe</title>
            <link rel="subsection" href="https://other.example/next" type="application/atom+xml"/>
            <link rel="http://opds-spec.org/acquisition" href="http://library.example/book.epub"/>
            <link rel="http://opds-spec.org/acquisition" href="javascript:alert(1)"/>
            <link rel="http://opds-spec.org/acquisition" href="https://user:pass@library.example/book.epub"/>
            <link rel="http://opds-spec.org/acquisition" href="https://cdn.example/book.epub"/>
            </entry><link rel="next" href="https://other.example/next"/>
        """), base)
        assertNull(page.entries.single().navigation)
        assertNull(page.next)
        assertEquals("https://cdn.example/book.epub", page.entries.single().acquisitions.single().url)
    }

    @Test
    fun rejectsDtdAndNonAtomResponses() {
        assertTrue(runCatching { OpdsCatalog.parse("<!DOCTYPE feed>" + feed(""), base) }.isFailure)
        assertTrue(runCatching { OpdsCatalog.parse("<html>login</html>", base) }.isFailure)
        assertTrue(runCatching { OpdsCatalog.parse(feed("<entry xml:base='https://other.example/'/>"), base) }.isFailure)
    }

    @Test
    fun enforcesTransportBoundsAndUrlRules() {
        assertTrue(runCatching { OpdsCatalog.readBounded(ByteArrayInputStream(ByteArray(2 * 1024 * 1024 + 1))) }.isFailure)
        assertTrue(runCatching { OpdsCatalog.secureUrl("http://library.example/opds") }.isFailure)
        assertTrue(runCatching { OpdsCatalog.secureUrl("https://user:pass@library.example/opds") }.isFailure)
        assertTrue(runCatching { OpdsCatalog.parse(feed("<entry><title>Book</title></entry>".repeat(501)), base) }.isFailure)
    }
}
