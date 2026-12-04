package org.koitharu.kotatsu.comic.source.adapter.customjson

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.koitharu.kotatsu.comic.source.ComicWork
import org.koitharu.kotatsu.legado.LegadoUrl
import org.koitharu.kotatsu.legado.MangaJsonResponse

class MangaParentIdMappingTest {
    @get:Rule val folder = TemporaryFolder()
    private val raw = """
        {"schemaVersion":1,"media":"manga-json","name":"Fixture","baseUrl":"https://library.example/",
         "searchEndpoint":"/search","searchParameter":"q",
         "search":{"rows":"items","title":"title","link":"id","idEndpoint":"/book","idParameter":"book"},
         "chapters":{"rows":"chapters","title":"title","link":"id","idEndpoint":"/pages",
                     "idParameter":"chapter","parentIdParameter":"book","carryIdParameter":"series"},
         "pages":{"rows":"pages"}}
    """.trimIndent()
    private val base = LegadoUrl.parse("https://library.example/")
    private val payload = """{"chapters":[{"title":"Chapter","id":12}]}"""

    @Test fun parentIdSurvivesRegistryAndAdapterRecreation() = runBlocking {
        val registry = MangaJsonRegistry(folder.root)
        val entry = registry.setEnabled(registry.create(raw), true)
        var requests = 0
        fun adapter() = entry.config().let { config ->
            MangaJsonAdapter(sourceId = entry.sourceId, name = config.name, base = config.base(),
                searchEndpoint = config.endpoint(), searchParameter = config.searchParameter,
                searchRules = config.search.rules(), chapterRules = config.chapters.rules(),
                pageRules = config.pages.rules(), enabled = true,
                ensureSourceEnabled = { registry.requireEnabled(entry) }, allowed = { true },
                loadJson = { url ->
                    requests++
                    when (url.encodedPath) {
                        "/search" -> """{"items":[{"title":"Book","id":"series-7"}]}"""
                        "/book" -> payload
                        "/pages" -> """{"pages":["/image.png"]}"""
                        else -> error("Unexpected path")
                    }
                })
        }
        val work = adapter().search("fixture").single()
        registry.saveBook(entry, work)
        val book = MangaJsonRegistry(folder.root).shelf().single().book
        val fresh = adapter()
        val chapter = fresh.chapters(ComicWork(book.sourceId, book.title, book.url)).single()
        assertEquals("https://library.example/pages?chapter=12&series=series-7", chapter.url)
        assertEquals("https://library.example/image.png", fresh.pages(chapter).single().url)
        assertEquals(3, requests)
        for (suffix in listOf("", "?book=1&book=2", "?book=%2Fbad", "?book", "?book=")) {
            assertTrue(runCatching {
                fresh.chapters(ComicWork(book.sourceId, book.title, "https://library.example/book$suffix"))
            }.isFailure)
        }
        assertEquals(3, requests)
    }

    @Test fun noImplicitOrDuplicateParameterCarry() {
        val rules = MangaJsonConfig.parse(raw).chapters.rules()
        val url = LegadoUrl.parse("https://library.example/book?book=series-7&other=secret")
        val item = MangaJsonResponse.items(base, url, payload, rules).single()
        assertFalse(item.url.contains("secret"))
        assertFalse(item.url.contains("other"))
        assertTrue(runCatching { MangaJsonResponse.validateEndpoint(base, rules.copy(carryIdParameter = "chapter")) }.isFailure)
        assertTrue(runCatching { MangaJsonResponse.validateEndpoint(base, rules.copy(idEndpoint = "/pages?series=old")) }.isFailure)
        assertTrue(runCatching { MangaJsonResponse.validateEndpoint(base, rules.copy(extraIdField = "id", extraIdParameter = "other")) }.isFailure)
    }

    @Test fun configurationRejectsParentCarryDuringSearchAndPartialDeclaration() {
        val config = MangaJsonConfig.parse(raw)
        assertTrue(runCatching { config.copy(search = config.chapters).validate() }.isFailure)
        assertTrue(runCatching { config.copy(chapters = config.chapters.copy(carryIdParameter = null)).validate() }.isFailure)
    }
}
