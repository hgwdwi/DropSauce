package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Offline, explicit conversion of a tiny static Legado manga subset to Workshop JSON.
 * Produces a review candidate only: no registry write, enabling, or network access.
 * Unknown nonempty fields are blockers rather than silently discarded behavior.
 */
internal object LegadoStaticMangaConverter {
    private val metadata = setOf("bookSourceName", "bookSourceUrl", "bookSourceType",
        "bookSourceGroup", "bookSourceComment", "enabled", "enabledExplore",
        "customOrder", "weight", "lastUpdateTime", "respondTime")
    private val groups = setOf("ruleSearch", "ruleToc", "ruleContent")
    private val query = Regex("""/[A-Za-z0-9_/-]*\?[A-Za-z][A-Za-z0-9_-]{0,47}=\{\{key\}\}""")

    private fun empty(value: Any?): Boolean = value == null || value == JsonNull ||
        value == JsonPrimitive("") || value == JsonObject(emptyMap())

    private fun JsonObject.literal(key: String): String {
        val value = this[key] as? JsonPrimitive ?: error("Missing literal $key")
        require(value.isString) { "Expected literal $key" }
        return value.content
    }

    private fun JsonObject.group(key: String, allowed: Set<String>): JsonObject {
        val group = this[key] as? JsonObject ?: error("Missing $key")
        require(group.all { (field, value) -> field in allowed || empty(value) }) {
            "Unsupported extra rule in $key"
        }
        return group
    }

    private fun css(raw: String, extraction: String? = null): String {
        require(raw.startsWith("@css:")) { "Explicit CSS required" }
        val body = raw.removePrefix("@css:")
        return if (extraction == null) {
            require('@' !in body)
            body
        } else {
            val suffix = "@$extraction"
            require(body.endsWith(suffix)) { "Unexpected extraction" }
            body.removeSuffix(suffix).also { require('@' !in it) }
        }
    }

    private fun fields(vararg values: Pair<String, String>) =
        JsonObject(values.associate { (key, value) -> key to JsonPrimitive(value) })

    fun convert(item: JsonObject): String {
        require(LegadoMediaClassification.classify(item) == LegadoMediaClassification.Kind.MANGA) {
            "Explicit manga type required"
        }
        require(item.all { (key, value) -> key in metadata || key in groups ||
            key == "searchUrl" || empty(value) }) { "Unsupported source field" }
        val base = LegadoUrl.parse(item.literal("bookSourceUrl"))
        require(base.isHttps && base.encodedPath == "/" && base.encodedQuery == null &&
            base.fragment == null && base.username.isEmpty() && base.password.isEmpty())
        val searchUrl = item.literal("searchUrl")
        require(query.matches(searchUrl)) { "Unsupported search request" }
        val search = item.group("ruleSearch", setOf("bookList", "name", "bookUrl"))
        val toc = item.group("ruleToc", setOf("chapterList", "chapterName", "chapterUrl"))
        val content = item.group("ruleContent", setOf("content"))
        val imageRule = content.literal("content")
        val attribute = listOf("src", "data-src", "data-original").singleOrNull {
            imageRule.endsWith("@$it")
        } ?: error("Explicit image attribute required")

        val candidate = JsonObject(mapOf(
            "schemaVersion" to JsonPrimitive(1),
            "media" to JsonPrimitive("manga"),
            "name" to JsonPrimitive(item.literal("bookSourceName")),
            "baseUrl" to JsonPrimitive(base.toString()),
            "searchUrl" to JsonPrimitive(searchUrl),
            "search" to fields(
                "rows" to css(search.literal("bookList")),
                "title" to css(search.literal("name"), "text"),
                "link" to css(search.literal("bookUrl"), "href")),
            "chapters" to fields(
                "rows" to css(toc.literal("chapterList")),
                "title" to css(toc.literal("chapterName"), "text"),
                "link" to css(toc.literal("chapterUrl"), "href")),
            "pages" to fields("selector" to css(imageRule, attribute), "attribute" to attribute),
        )).toString()
        // Use the production parser, including its strict selector/origin constraints.
        MangaWorkshopSource.parse(candidate)
        return candidate
    }
}
