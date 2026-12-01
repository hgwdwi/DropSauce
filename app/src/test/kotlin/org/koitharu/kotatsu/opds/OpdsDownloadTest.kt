package org.koitharu.kotatsu.opds

import org.junit.Assert.*
import org.junit.Test

class OpdsDownloadTest {
    private val page = "https://library.example/opds"
    private val rel = "http://opds-spec.org/acquisition/open-access"
    private val link = OpdsLink("https://library.example/books/1", "", "application/epub+zip", rel)

    @Test
    fun acceptsExplicitSameOriginFormats() {
        assertEquals("epub", OpdsDownload.extension(page, link))
        assertEquals("cbz", OpdsDownload.extension(page, link.copy(type = "application/vnd.comicbook+zip")))
        assertEquals("pdf", OpdsDownload.extension(page, link.copy(type = "application/pdf")))
    }

    @Test
    fun rejectsCrossOriginPaidAndUnsupportedAcquisitions() {
        assertNull(OpdsDownload.extension(page, link.copy(url = "https://other.example/book")))
        assertNull(OpdsDownload.extension(page, link.copy(url = "https://library.example:8443/book")))
        assertNull(OpdsDownload.extension(page, link.copy(url = "http://library.example/book")))
        assertNull(OpdsDownload.extension(page, link.copy(rel = "http://opds-spec.org/acquisition/buy")))
        assertNull(OpdsDownload.extension(page, link.copy(type = "text/html")))
    }

    @Test
    fun makesSafeLocalFileNames() {
        val result = OpdsDownload.fileName("../unsafe/name", "epub")
        assertFalse(result.contains('/'))
        assertTrue(result.endsWith(".epub"))
        assertEquals("Book.pdf", OpdsDownload.fileName("...", "pdf"))
    }

    @Test
    fun savedProfilesRejectCredentialsAndQuerySecrets() {
        assertEquals(page, OpdsProfiles.canonical(page))
        listOf("http://library.example/opds", "https://u:p@library.example/opds",
            "$page?token=secret", "$page#fragment").forEach {
            assertTrue(runCatching { OpdsProfiles.canonical(it) }.isFailure)
        }
    }
}
