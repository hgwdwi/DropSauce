package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Test
import org.jsoup.Jsoup
import java.io.File

class Rc4SourcePackTest {
    private val folder = listOf(File("samples/rc4-light-novel"), File("../samples/rc4-light-novel"))
        .first { it.isDirectory }
    private fun read(name: String) = File(folder, name).readText()

    @Test fun fixtureRulesKeepChapterOrderAndIllustrations() {
        val source = LegadoSourcePreflight.inspect(read("fixture-source.json")).single()
        assertTrue(source.issues.toString(), source.supportedSubset)
        val reader = LegadoCssReader(source)
        val book = reader.searchResults(read("catalog.html"), reader.searchUrl("test")).single()
        val chapters = reader.chapters(read("book.html"), book.url)
        assertEquals(3, chapters.size)
        val cover = reader.chapterHtml(read("cover.html"), chapters[0].url, preserveIllustrations = true)
        assertEquals(1, Jsoup.parseBodyFragment(cover).select("img").size)
        val body = Jsoup.parseBodyFragment(reader.chapterHtml(read("ch1.html"), chapters[1].url, preserveIllustrations = true))
        assertEquals(1, body.select("ruby rt").size)
        assertEquals(1, body.select("img").size)
        assertTrue(body.select("img").single().attr("src").endsWith("/mono.png"))
        for (name in listOf("color.png", "mono.png")) {
            val bytes = File(folder, name).readBytes()
            assertArrayEquals(byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a), bytes.copyOfRange(0, 8))
        }
    }

    @Test fun wikiCandidatesMatchDocumentedApiResponseShapeAndSinglePageFixture() {
        for (source in LegadoSourcePreflight.inspect(read("wikisource-candidates.json"))) {
            assertTrue(source.issues.toString(), source.supportedSubset)
            val reader = LegadoCssReader(source)
            val url = source.url + "/wiki/Test"
            val response = """{"query":{"pages":[{"title":"Test","fullurl":"$url"}]}}"""
            val book = reader.searchResults(response, reader.searchUrl("Test")).single()
            val page = """<html><head><link rel="canonical" href="$url"></head><body><h1>Test</h1><div id="mw-content-text"><div class="mw-parser-output"><p>Body</p></div></div></body></html>"""
            assertEquals(url, reader.chapters(page, book.url).single().url)
            assertEquals("Body", Jsoup.parseBodyFragment(reader.chapterHtml(page, url)).text())
        }
    }
}
