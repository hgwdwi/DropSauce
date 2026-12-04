package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Test

class WorkshopMetadataTest {
    private val form = WorkshopForm(url = "https://novels.example/", intro = ".intro",
        kind = ".genre", lastChapter = ".latest", cover = "img.cover", coverAttribute = "data-src")
    private val search = """<div class="book"><a href="/book">Novel</a>
        <span class="author">Writer</span><p class="intro">Description</p>
        <span class="genre">Fantasy</span><span class="latest">Chapter 10</span>
        <img class="cover" data-src="/cover.jpg"></div>"""
    private val toc = """<div class="chapter"><a href="/chapter">Chapter 1</a></div>"""
    private val content = """<div id="content">Readable text.</div>"""

    @Test fun metadataRoundTripsAndExportsDisabled() {
        assertEquals(form, WorkshopForm.fromJson(form.json()))
        val source = LegadoSourcePreflight.inspect(SourceWorkshop.exportDraft(form.json())).single()
        assertTrue(source.supportedSubset)
        assertFalse(source.enabled)
        assertTrue(source.original.toString().contains("@css:img.cover@data-src"))
    }

    @Test fun previewExtractsMetadataAndSameOriginCover() {
        val result = SourceWorkshop.test(form.json(), search, toc, content)
        assertEquals("Writer", result.author)
        assertEquals("Description", result.intro)
        assertEquals("Fantasy", result.kind)
        assertEquals("Chapter 10", result.lastChapter)
        assertTrue(result.hasCover)
    }

    @Test fun foreignCoverIsNotAcceptedAndMissingFieldsAreOptional() {
        val result = SourceWorkshop.test(form.json(), search.replace("/cover.jpg", "https://foreign.example/cover.jpg"), toc, content)
        assertFalse(result.hasCover)
        val absent = SourceWorkshop.test(form.json(), """<div class="book"><a href="/book">Novel</a></div>""", toc, content)
        assertNull(absent.intro)
        assertFalse(absent.hasCover)
    }

    @Test fun coverExtractionAllowlist() {
        assertTrue(runCatching { SourceWorkshop.validate(form.json().replace("@data-src", "@href")) }.isFailure)
        assertTrue(runCatching { SourceWorkshop.validate(form.json().replace("@data-src", "@js:alert(1)")) }.isFailure)
    }
}
