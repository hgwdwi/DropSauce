package org.koitharu.kotatsu.opds

import org.junit.Assert.*
import org.junit.Test

class Opds2CatalogTest {
    private val base = "https://library.example/opds/root"

    @Test
    fun detectsBothCatalogFormats() {
        val json = """{"metadata":{"title":"Books"},"publications":[]}"""
        val xml = """<feed xmlns="http://www.w3.org/2005/Atom"><title>Books</title></feed>"""
        assertEquals("Books", OpdsCatalog.parseCatalog("\uFEFF  $json", base).title)
        assertEquals("Books", OpdsCatalog.parseCatalog(xml, base).title)
    }

    @Test
    fun mapsNavigationPublicationsAuthorsAndNextPage() {
        val page = Opds2Catalog.parse("""
            {"metadata":{"title":{"zh":"书库","en":"Library"}},
             "navigation":[{"title":"Comics","href":"comics","type":"application/opds+json"}],
             "publications":[{"metadata":{"title":"Novel","author":[{"name":"Author A"},"Author B"]},
               "links":[{"href":"/files/novel.epub","type":"application/epub+zip",
                 "rel":["http://opds-spec.org/acquisition/open-access"]}]}],
             "links":[{"rel":["next"],"href":"?page=2","type":"application/opds+json"}]}
        """.trimIndent(), base)
        assertEquals("书库", page.title)
        assertEquals("https://library.example/opds/comics", page.entries.first().navigation?.url)
        assertEquals("Author A, Author B", page.entries.last().author)
        assertEquals("epub", OpdsDownload.extension(base, page.entries.last().acquisitions.single()))
        assertEquals("https://library.example/opds/root?page=2", page.next?.url)
    }

    @Test
    fun groupSelfLinksAndInlineFallback() {
        val page = Opds2Catalog.parse("""
          {"metadata":{"title":"Catalog"},"groups":[
            {"metadata":{"title":"Collection"},"links":[{"rel":"self","type":"application/opds+json","href":"group"}],
             "publications":[]},
            {"metadata":{"title":"Inline"},"navigation":[{"title":"Next","type":"application/opds+json","href":"another"}]}]}
        """.trimIndent(), base)
        assertEquals(listOf("Collection", "Next"), page.entries.map { it.title })
    }

    @Test
    fun rejectsUnsafeLinksAndDisablesIndirectAcquisition() {
        val page = Opds2Catalog.parse("""
            {"metadata":{"title":"Books"},
             "navigation":[{"title":"Wrong origin","href":"https://other.example/x","type":"application/opds+json"},
               {"title":"Template","href":"/search?q={query}","type":"application/opds+json","templated":true}],
             "publications":[{"metadata":{"title":"Novel"},"links":[
               {"href":"https://u:p@library.example/a","type":"application/epub+zip","rel":"http://opds-spec.org/acquisition"},
               {"href":"http://library.example/a","type":"application/epub+zip","rel":"http://opds-spec.org/acquisition"},
               {"href":"/paid.epub","type":"application/epub+zip","rel":["http://opds-spec.org/acquisition","http://opds-spec.org/acquisition/buy"]},
               {"href":"/indirect.epub","type":"application/epub+zip","rel":"http://opds-spec.org/acquisition","properties":{"indirectAcquisition":[]}}
             ]}]}
        """.trimIndent(), base)
        assertEquals(1, page.entries.size)
        assertEquals(2, page.entries.single().acquisitions.size)
        assertTrue(page.entries.single().acquisitions.all { OpdsDownload.extension(base, it) == null })
    }

    @Test
    fun rejectsNonCatalogAndExcessiveNesting() {
        assertTrue(runCatching { Opds2Catalog.parse("""{"metadata":{"title":"Not a catalog"}}""", base) }.isFailure)
        assertTrue(runCatching { Opds2Catalog.parse("[".repeat(33) + "]".repeat(33), base) }.isFailure)
    }
}
