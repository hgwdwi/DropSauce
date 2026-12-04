package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.*

internal data class MangaWorkshopForm(
    val name: String = "My manga source",
    val baseUrl: String = "https://example.invalid/",
    val searchUrl: String = "/search?q={{key}}",
    val searchRows: String = ".book",
    val searchTitle: String = "a",
    val searchLink: String = "a",
    val chapterRows: String = ".chapter",
    val chapterTitle: String = "a",
    val chapterLink: String = "a",
    val pageSelector: String = ".reader img",
    val pageAttribute: String = "src",
    val searchTitleAttribute: String? = null,
    val chapterTitleAttribute: String? = null,
) {
    fun json(): String {
        val obj = buildJsonObject {
            put("schemaVersion", 1)
            put("media", "manga")
            put("name", name)
            put("baseUrl", baseUrl)
            put("searchUrl", searchUrl)
            put("search", buildJsonObject { put("rows", searchRows); put("title", searchTitle); put("link", searchLink); searchTitleAttribute?.let { put("titleAttribute", it) } })
            put("chapters", buildJsonObject { put("rows", chapterRows); put("title", chapterTitle); put("link", chapterLink); chapterTitleAttribute?.let { put("titleAttribute", it) } })
            put("pages", buildJsonObject { put("selector", pageSelector); put("attribute", pageAttribute) })
        }
        return Json { prettyPrint = true }.encodeToString(JsonObject.serializer(), obj)
    }

    companion object {
        fun fromJson(raw: String): MangaWorkshopForm {
            val source = MangaWorkshopSource.parse(raw)
            val original = Json.parseToJsonElement(raw) as JsonObject
            val form = MangaWorkshopForm(source.name, (original["baseUrl"] as JsonPrimitive).content,
                source.searchUrl, source.search.rows, source.search.title, source.search.link,
                source.chapters.rows, source.chapters.title, source.chapters.link,
                source.pages.selector, source.pages.attribute, source.search.titleAttribute, source.chapters.titleAttribute)
            require(Json.parseToJsonElement(form.json()) == original)
            return form
        }
    }
}
