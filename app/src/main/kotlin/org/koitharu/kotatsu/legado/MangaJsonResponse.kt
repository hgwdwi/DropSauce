package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl

/**
 * Restricted JSON response parsing for a future user-configured comic adapter.
 * No request execution, JS, JSONPath filters, expressions, ID-to-URL synthesis or redirects.
 * Paths consist solely of explicit object-property names; lists must be JSON arrays.
 */
internal object MangaJsonResponse {
    const val MAX_BYTES = 256 * 1024
    private const val MAX_DEPTH = 32
    private val property = Regex("[A-Za-z_][A-Za-z0-9_-]{0,63}")

    data class ListRules(val rows: String, val title: String, val link: String,
        val groupRows: String? = null, val reverseGroups: Boolean = false, val reverseItems: Boolean = false)
    data class PageRules(val rows: String, val link: String? = null)

    private fun path(raw: String, allowRoot: Boolean): List<String> {
        if (raw == "$" && allowRoot) return emptyList()
        require(raw.length in 1..512)
        val normalized = if (raw.startsWith("$.")) raw.substring(2) else raw
        val names = normalized.split('.')
        require(names.size in 1..12 && names.all(property::matches)) { "Unsupported JSON property path" }
        return names
    }

    fun validate(rules: ListRules) {
        path(rules.rows, true)
        path(rules.title, false)
        path(rules.link, false)
        rules.groupRows?.let { path(it, false) }
        require(!rules.reverseGroups || rules.groupRows != null)
    }

    fun validate(rules: PageRules) {
        path(rules.rows, true)
        rules.link?.let { path(it, false) }
    }

    private fun at(root: JsonElement, names: List<String>): JsonElement {
        var value = root
        for (name in names) {
            value = (value as? JsonObject)?.get(name) ?: error("Missing JSON property")
        }
        return value
    }

    private fun parse(raw: String): JsonElement {
        require(raw.length in 1..MAX_BYTES && raw.toByteArray(Charsets.UTF_8).size <= MAX_BYTES)
        var depth = 0
        var quoted = false
        var escaped = false
        for (c in raw) {
            if (quoted) {
                if (escaped) escaped = false
                else if (c == '\\') escaped = true
                else if (c == '"') quoted = false
            } else when (c) {
                '"' -> quoted = true
                '{', '[' -> { depth++; require(depth <= MAX_DEPTH) { "JSON depth limit" } }
                '}', ']' -> { depth--; require(depth >= 0) }
            }
        }
        require(depth == 0 && !quoted)
        return Json.parseToJsonElement(raw)
    }

    private fun string(element: JsonElement, max: Int): String {
        val primitive = element as? JsonPrimitive ?: error("Expected JSON string")
        require(primitive.isString)
        val value = primitive.content.trim()
        require(value.length in 1..max && value.none { it.isISOControl() })
        return value
    }

    private fun validateDocument(base: HttpUrl, responseUrl: HttpUrl) {
        require(base.isHttps && responseUrl.isHttps)
        require(base.username.isEmpty() && base.password.isEmpty())
        require(responseUrl.username.isEmpty() && responseUrl.password.isEmpty())
        require(LegadoRedirectPolicy.isSameOrigin(base, responseUrl))
    }

    private fun target(base: HttpUrl, responseUrl: HttpUrl, value: JsonElement, cdn: HttpUrl? = null): String {
        val raw = string(value, 4096)
        require(!raw.startsWith("#"))
        val url = LegadoUrl.resolve(responseUrl, raw) ?: error("Invalid JSON link")
        require(url.isHttps && url.username.isEmpty() && url.password.isEmpty())
        require(LegadoRedirectPolicy.isSameOrigin(base, url) ||
            (cdn != null && LegadoRedirectPolicy.isSameOrigin(cdn, url)))
        return url.newBuilder().fragment(null).build().toString()
    }

    fun items(base: HttpUrl, responseUrl: HttpUrl, raw: String, rules: ListRules,
              allowEmpty: Boolean = false): List<MangaWorkshopSource.Item> {
        validateDocument(base, responseUrl)
        val rowsPath = path(rules.rows, true)
        val titlePath = path(rules.title, false)
        val linkPath = path(rules.link, false)
        validate(rules)
        val outer = at(parse(raw), rowsPath) as? JsonArray ?: error("Expected JSON result array")
        require(outer.size <= MangaWorkshopSource.MAX_PAGES)
        val groupPath = rules.groupRows?.let { path(it, false) }
        val rows = if (groupPath == null) {
            if (rules.reverseItems) outer.asReversed() else outer
        } else {
            val flattened = ArrayList<JsonElement>()
            val groups = if (rules.reverseGroups) outer.asReversed() else outer
            for (group in groups) {
                require(group is JsonObject)
                val members = at(group, groupPath) as? JsonArray ?: error("Expected JSON group array")
                require(members.size <= MangaWorkshopSource.MAX_PAGES - flattened.size)
                flattened.addAll(if (rules.reverseItems) members.asReversed() else members)
            }
            flattened
        }
        require(rows.size in (if (allowEmpty) 0 else 1)..MangaWorkshopSource.MAX_PAGES)
        val items = rows.map { row ->
            require(row is JsonObject)
            MangaWorkshopSource.Item(string(at(row, titlePath), 300),
                target(base, responseUrl, at(row, linkPath)))
        }
        require(items.map { it.url }.distinct().size == items.size)
        return items
    }

    fun pages(base: HttpUrl, responseUrl: HttpUrl, raw: String, rules: PageRules,
              cdn: HttpUrl? = null): List<String> {
        validateDocument(base, responseUrl)
        if (cdn != null) {
            require(cdn.isHttps && cdn.username.isEmpty() && cdn.password.isEmpty() &&
                cdn.encodedPath == "/" && cdn.encodedQuery == null && cdn.fragment == null)
        }
        val rowsPath = path(rules.rows, true)
        val linkPath = rules.link?.let { path(it, false) }
        val rows = at(parse(raw), rowsPath) as? JsonArray ?: error("Expected JSON page array")
        require(rows.size in 1..MangaWorkshopSource.MAX_PAGES)
        val urls = rows.map { row ->
            val value = if (linkPath == null) row else at(row, linkPath)
            target(base, responseUrl, value, cdn)
        }
        require(urls.distinct().size == urls.size) { "Duplicate JSON page links" }
        return urls
    }
}
