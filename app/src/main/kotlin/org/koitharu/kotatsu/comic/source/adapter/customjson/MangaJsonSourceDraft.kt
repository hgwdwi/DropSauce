package org.koitharu.kotatsu.comic.source.adapter.customjson

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Safe, non-scripted wizard model for creating a JSON comic source.
 * Paths are literal JSON object properties (for example data.items); no JSONPath, JS or templates.
 */
internal data class MangaJsonSourceDraft(
    val name: String,
    val baseUrl: String,
    val searchEndpoint: String,
    val searchParameter: String,
    val searchRows: String,
    val searchTitle: String,
    val searchLink: String,
    val chapterRows: String,
    val chapterTitle: String,
    val chapterLink: String,
    val pageRows: String,
    val pageLink: String? = null,
    val imageCdn: String = "",
) {
    fun build(): MangaJsonConfig {
        val config = MangaJsonConfig(
            schemaVersion = 1,
            media = "manga-json",
            name = name.trim(),
            baseUrl = baseUrl.trim(),
            searchEndpoint = searchEndpoint.trim(),
            searchParameter = searchParameter.trim(),
            search = MangaJsonConfig.ListFields(
                rows = searchRows.trim(),
                title = searchTitle.trim(),
                link = searchLink.trim(),
            ),
            chapters = MangaJsonConfig.ListFields(
                rows = chapterRows.trim(),
                title = chapterTitle.trim(),
                link = chapterLink.trim(),
            ),
            pages = MangaJsonConfig.PageFields(
                rows = pageRows.trim(),
                link = pageLink?.trim()?.takeIf(String::isNotEmpty),
            ),
            cdn = imageCdn.trim(),
        )
        return config.validate()
    }

    /** Preview is the exact, importable schema; it contains no credentials or arbitrary headers. */
    fun previewJson(): String = Json {
        prettyPrint = true
        encodeDefaults = true
    }.encodeToString(build())

    fun searchRequestPreview(sampleQuery: String): String {
        require(sampleQuery.isNotBlank() && sampleQuery.length <= 256)
        return build().searchPreview(sampleQuery)
    }

    companion object {
        fun fromConfig(raw: String): MangaJsonSourceDraft {
            val config = MangaJsonConfig.parse(raw)
            require(config.search.format == "json" && config.chapters.format == "json" &&
                config.pages.format == "json") { "Wizard currently edits JSON response sources only" }
            return MangaJsonSourceDraft(
                name = config.name,
                baseUrl = config.baseUrl,
                searchEndpoint = config.searchEndpoint,
                searchParameter = config.searchParameter,
                searchRows = config.search.rows,
                searchTitle = config.search.title,
                searchLink = config.search.link,
                chapterRows = config.chapters.rows,
                chapterTitle = config.chapters.title,
                chapterLink = config.chapters.link,
                pageRows = config.pages.rows,
                pageLink = config.pages.link,
                imageCdn = config.cdn,
            )
        }
    }
}
