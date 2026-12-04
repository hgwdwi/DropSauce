package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.koitharu.kotatsu.comic.source.adapter.customjson.MangaJsonConfig

/** Pure authoring helper. Does not fetch samples, register or enable a source. */
internal object JsonMangaWizard {
    data class Form(
        val name: String = "",
        val base: String = "",
        val endpoint: String = "",
        val parameter: String = "q",
        val mode: String = "query",
        val search: String = "",
        val chapters: String = "",
        val pages: String = "",
        val cdn: String = "",
    ) {
        fun generate(): String {
            fun mapping(raw: String): JsonObject {
                require(raw.length in 1..4096)
                return Json.parseToJsonElement(raw) as? JsonObject ?: error("Expected mapping object")
            }
            val raw = JsonObject(mapOf(
                "schemaVersion" to JsonPrimitive(1),
                "media" to JsonPrimitive("manga-json"),
                "name" to JsonPrimitive(name),
                "baseUrl" to JsonPrimitive(base),
                "searchEndpoint" to JsonPrimitive(endpoint),
                "searchParameter" to JsonPrimitive(parameter),
                "searchMode" to JsonPrimitive(mode),
                "search" to mapping(search),
                "chapters" to mapping(chapters),
                "pages" to mapping(pages),
                "cdn" to JsonPrimitive(cdn),
            )).toString()
            val config = MangaJsonConfig.parse(raw)
            require(config.search.format == "json" && config.chapters.format == "json" && config.pages.format == "json")
            return raw
        }
    }

    data class Result(val works: Int, val chapters: Int, val pages: Int)

    fun preview(raw: String, query: String, searchSample: String,
                chapterSample: String, pageSample: String): Result {
        val config = MangaJsonConfig.parse(raw)
        require(config.search.format == "json" && config.chapters.format == "json" && config.pages.format == "json")
        require(query.isNotBlank() && query.length <= 256)
        require(listOf(searchSample, chapterSample, pageSample).all {
            it.length in 1..WorkshopJsonAnalyzer.MAX_SAMPLE
        })
        val base = config.base()
        val works = MangaJsonResponse.items(base, config.searchUrl(query), searchSample, config.search.rules())
        val chapters = MangaJsonResponse.items(base, LegadoUrl.parse(works.first().url),
            chapterSample, config.chapters.rules())
        val pages = MangaJsonResponse.pages(base, LegadoUrl.parse(chapters.first().url),
            pageSample, config.pages.rules(), config.imageCdn())
        return Result(works.size, chapters.size, pages.size)
    }
}
