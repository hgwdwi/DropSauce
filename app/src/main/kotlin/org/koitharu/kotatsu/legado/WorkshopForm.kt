package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Form fields contain selectors, not executable rules. The extraction type is fixed per field. */
internal data class WorkshopForm(
    val name: String = "My novel source",
    val url: String = "https://example.invalid/",
    val searchUrl: String = "/search?q={{key}}",
    val bookList: String = ".book",
    val bookName: String = "a",
    val bookUrl: String = "a",
    val author: String = ".author",
    val chapterList: String = ".chapter",
    val chapterName: String = "a",
    val chapterUrl: String = "a",
    val content: String = "#content",
    val intro: String = "",
    val kind: String = "",
    val lastChapter: String = "",
    val cover: String = "",
    val coverAttribute: String = "src",
) {
    fun json(): String {
        fun selector(value: String, extraction: String? = null): String =
            if (value.isBlank()) "" else "@css:" + value + if (extraction == null) "" else "@$extraction"
        val root = buildJsonObject {
            put("bookSourceName", name)
            put("bookSourceUrl", url)
            put("bookSourceType", 0)
            put("enabled", true)
            put("searchUrl", searchUrl)
            put("ruleSearch", buildJsonObject {
                put("bookList", selector(bookList))
                put("name", selector(bookName, "text"))
                put("bookUrl", selector(bookUrl, "href"))
                if (author.isNotBlank()) put("author", selector(author, "text"))
                if (intro.isNotBlank()) put("intro", selector(intro, "text"))
                if (kind.isNotBlank()) put("kind", selector(kind, "text"))
                if (lastChapter.isNotBlank()) put("lastChapter", selector(lastChapter, "text"))
                if (cover.isNotBlank()) {
                    require(coverAttribute in setOf("src", "data-src", "data-original"))
                    put("coverUrl", selector(cover, coverAttribute))
                }
            })
            put("ruleToc", buildJsonObject {
                put("chapterList", selector(chapterList))
                put("chapterName", selector(chapterName, "text"))
                put("chapterUrl", selector(chapterUrl, "href"))
            })
            put("ruleContent", buildJsonObject { put("content", selector(content, "html")) })
        }
        return Json { prettyPrint = true }.encodeToString(JsonObject.serializer(), root)
    }

    companion object {
        /** Refuse conversion rather than discard unsupported or unrepresentable fields. */
        fun fromJson(raw: String): WorkshopForm {
            val original = SourceWorkshop.validate(raw).original
            fun JsonObject.text(key: String): String = (this[key] as? JsonPrimitive)?.content.orEmpty()
            fun field(group: String, key: String, extract: String? = null): String {
                val rule = (original[group] as? JsonObject)?.text(key).orEmpty()
                if (rule.isEmpty()) return ""
                val parsed = LegadoSourcePreflight.parseRule(rule, extract == null)
                require(parsed.extraction == extract)
                return parsed.selector
            }
            val coverRule = (original["ruleSearch"] as? JsonObject)?.text("coverUrl").orEmpty()
                .takeIf { it.isNotBlank() }?.let { LegadoSourcePreflight.parseRule(it, false) }
            val form = WorkshopForm(
                name = original.text("bookSourceName"), url = original.text("bookSourceUrl"),
                searchUrl = original.text("searchUrl"),
                bookList = field("ruleSearch", "bookList"),
                bookName = field("ruleSearch", "name", "text"),
                bookUrl = field("ruleSearch", "bookUrl", "href"),
                author = field("ruleSearch", "author", "text"),
                chapterList = field("ruleToc", "chapterList"),
                chapterName = field("ruleToc", "chapterName", "text"),
                chapterUrl = field("ruleToc", "chapterUrl", "href"),
                content = field("ruleContent", "content", "html"),
                intro = field("ruleSearch", "intro", "text"),
                kind = field("ruleSearch", "kind", "text"),
                lastChapter = field("ruleSearch", "lastChapter", "text"),
                cover = coverRule?.selector.orEmpty(),
                coverAttribute = coverRule?.extraction ?: "src",
            )
            // Strict object equality avoids silently normalizing omitted or differently typed fields.
            require(Json.parseToJsonElement(form.json()) == original) { "Source cannot be represented without loss" }
            return form
        }
    }
}
