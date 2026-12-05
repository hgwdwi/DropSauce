package org.koitharu.kotatsu.comic.source.adapter.customjson

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MangaJsonSourceDraftTest {

    private fun draft() = MangaJsonSourceDraft(
        name = "Fixture Source",
        baseUrl = "https://manga.example/",
        searchEndpoint = "/api/search",
        searchParameter = "keyword",
        searchRows = "data.items",
        searchTitle = "name",
        searchLink = "detail_url",
        chapterRows = "data.chapters",
        chapterTitle = "chapter_name",
        chapterLink = "chapter_url",
        pageRows = "data.images",
        pageLink = null,
    )

    @Test fun buildsImportableValidatedJsonAndSearchPreview() {
        val draft = draft()
        val json = draft.previewJson()
        val parsed = MangaJsonConfig.parse(json)
        assertEquals("Fixture Source", parsed.name)
        assertEquals("data.items", parsed.search.rows)
        assertEquals("data.chapters", parsed.chapters.rows)
        assertEquals("data.images", parsed.pages.rows)
        assertEquals("GET https://manga.example/api/search?keyword=sample", draft.searchRequestPreview("sample"))
    }

    @Test fun roundTripsThroughWizardDraft() {
        val raw = draft().previewJson()
        val edited = MangaJsonSourceDraft.fromConfig(raw).copy(name = "Renamed").previewJson()
        assertEquals("Renamed", MangaJsonConfig.parse(edited).name)
    }

    @Test fun rejectsInvalidOriginAndExecutableOrExpressionPaths() {
        val invalid = listOf(
            draft().copy(baseUrl = "http://manga.example/"),
            draft().copy(searchEndpoint = "https://other.example/search"),
            draft().copy(searchRows = "$.data.items[0]"),
            draft().copy(searchTitle = "@js:run()"),
            draft().copy(pageLink = "image.url;eval()"),
            draft().copy(name = "  "),
        )
        invalid.forEach { candidate ->
            assertTrue(runCatching { candidate.previewJson() }.isFailure)
        }
    }

    @Test fun optionalImageCdnMustBeAnHttpsOrigin() {
        assertTrue(runCatching { draft().copy(imageCdn = "http://cdn.example/").build() }.isFailure)
        assertEquals("https://cdn.example/", MangaJsonConfig.parse(
            draft().copy(imageCdn = "https://cdn.example/").previewJson(),
        ).cdn)
    }
}
