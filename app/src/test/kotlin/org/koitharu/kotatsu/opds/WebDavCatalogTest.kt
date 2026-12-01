package org.koitharu.kotatsu.opds

import org.junit.Assert.*
import org.junit.Test

class WebDavCatalogTest {
    private val base = "https://nas.example/books/"
    private fun response(href: String, type: String = "", status: Int = 200, size: Long = 100) =
        """<d:response><d:href>$href</d:href><d:propstat><d:prop><d:resourcetype>$type</d:resourcetype><d:getcontentlength>$size</d:getcontentlength></d:prop><d:status>HTTP/1.1 $status Result</d:status></d:propstat></d:response>"""
    private fun parse(vararg items: String) = WebDavCatalog.parse(
        """<d:multistatus xmlns:d="DAV:">${items.joinToString("")}</d:multistatus>""", base)

    @Test
    fun listsDirectCollectionsAndSupportedFiles() {
        val page = parse(
            response("/books/", "<d:collection/>"),
            response("/books/manga/", "<d:collection/>"),
            response("/books/%E5%B0%8F%E8%AA%AC.epub"),
            response("/books/volume.cbz"),
            response("/books/document.pdf"),
            response("/books/notes.txt")
        )
        assertEquals(4, page.entries.size)
        assertEquals("https://nas.example/books/manga/", page.entries.first().navigation?.url)
        val novel = page.entries.single { it.title == "小説" }
        assertEquals("epub", OpdsDownload.extension(base, novel.acquisitions.single()))
    }

    @Test
    fun rejectsUnrelatedAndAmbiguousMembers() {
        val page = parse(
            response("https://other.example/books/evil.epub"),
            response("https://nas.example:8443/books/file.epub"),
            response("/books/sub/file.epub"),
            response("/private/file.epub"),
            response("/books/slash%2Fname.epub"),
            response("/books/double%252Fname.epub"),
            response("/books/query.epub?token=secret"),
            response("/books/valid.epub")
        )
        assertEquals(listOf("valid"), page.entries.map { it.title })
    }

    @Test
    fun skipsFailedUnsupportedAndOversizedResources() {
        val page = parse(
            response("/books/failed.epub", status = 404),
            response("/books/huge.cbz", size = OpdsDownload.MAX_BYTES + 1),
            response("/books/empty.epub", size = 0),
            response("/books/ref.epub", "<d:redirectref/>"),
            response("/books/good.pdf")
        )
        assertEquals(listOf("good"), page.entries.map { it.title })
    }

    @Test
    fun requiresDavNamespaceAndSecureDirectory() {
        assertEquals(base, WebDavCatalog.directory("https://nas.example/books").toString())
        assertTrue(runCatching { WebDavCatalog.directory("http://nas.example/books") }.isFailure)
        assertTrue(runCatching { WebDavCatalog.directory(base + "?secret=x") }.isFailure)
        assertTrue(runCatching { WebDavCatalog.parse("<multistatus xmlns='urn:other'/>", base) }.isFailure)
        assertTrue(runCatching { WebDavCatalog.parse("<!DOCTYPE x><multistatus xmlns='DAV:'/>", base) }.isFailure)
        val page = WebDavCatalog.parse(
            """<multistatus xmlns="DAV:"><response><href>/books/a.epub</href><propstat><prop><resourcetype/></prop><status>HTTP/1.1 200 OK</status></propstat></response></multistatus>""", base)
        assertEquals("a", page.entries.single().title)
    }
}
