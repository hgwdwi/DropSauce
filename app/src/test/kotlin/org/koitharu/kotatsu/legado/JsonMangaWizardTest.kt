package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Test
import org.koitharu.kotatsu.comic.source.adapter.customjson.MangaJsonConfig

class JsonMangaWizardTest {
    private val form = JsonMangaWizard.Form(
        name = "Synthetic comics", base = "https://comics.example/",
        endpoint = "/search", parameter = "q",
        search = """{"rows":"data","title":"name","link":"url"}""",
        chapters = """{"rows":"data","title":"title","link":"url"}""",
        pages = """{"rows":"images"}""",
    )
    private val works = """{"data":[{"name":"One","url":"/work/1"}]}"""
    private val chapters = """{"data":[{"title":"Chapter","url":"/chapter/1"}]}"""
    private val pages = """{"images":["/img/1.png","/img/2.png"]}"""

    @Test fun generatedDraftRunsThroughProductionParserAndSamples() {
        val raw = form.generate()
        assertEquals("manga-json", MangaJsonConfig.parse(raw).media)
        assertEquals(JsonMangaWizard.Result(1, 1, 2), JsonMangaWizard.preview(raw, "test", works, chapters, pages))
    }

    @Test fun explicitIdMappingWorksInFormSearchMode() {
        val raw = form.copy(mode = "form",
            search = """{"rows":"data","title":"name","link":"id","idEndpoint":"/chapters","idParameter":"work"}""",
            chapters = """{"rows":"data","title":"title","link":"id","idEndpoint":"/pages","idParameter":"chapter"}"""
        ).generate()
        assertEquals("form", MangaJsonConfig.parse(raw).searchMode)
        assertEquals(JsonMangaWizard.Result(1, 1, 2), JsonMangaWizard.preview(raw, "test",
            """{"data":[{"name":"One","id":12}]}""",
            """{"data":[{"title":"Chapter","id":34}]}""", pages))
    }

    @Test fun rejectsInvalidConfigAndCrossOriginSamples() {
        assertTrue(runCatching { form.copy(endpoint = "https://foreign.example/search").generate() }.isFailure)
        assertTrue(runCatching { form.copy(search = "{}").generate() }.isFailure)
        assertTrue(runCatching { JsonMangaWizard.preview(form.generate(), "test",
            works, chapters, """{"images":["https://foreign.example/img.png"]}""") }.isFailure)
    }

    @Test fun explicitlyDeclaredCdnCanBePreviewed() {
        val raw = form.copy(cdn = "https://images.example/").generate()
        assertEquals(JsonMangaWizard.Result(1, 1, 1), JsonMangaWizard.preview(raw, "test",
            works, chapters, """{"images":["https://images.example/img.png"]}"""))
    }
}
