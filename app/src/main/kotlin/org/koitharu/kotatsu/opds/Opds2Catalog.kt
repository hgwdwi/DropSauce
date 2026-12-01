package org.koitharu.kotatsu.opds

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl

/** OPDS 2 catalog subset; no commerce, DRM, authentication documents or templated requests. */
internal object Opds2Catalog {
    private const val MAX_CHARS = 2 * 1024 * 1024
    private const val MAX_ENTRIES = 500
    private const val MAX_GROUPS = 50
    private const val ACQUISITION = "http://opds-spec.org/acquisition"

    private fun JsonElement?.string(): String? =
        (this as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    private fun JsonObject.string(key: String): String? = this[key].string()
    private fun JsonObject.objects(key: String): List<JsonObject> = when (val value = this[key]) {
        null -> emptyList()
        is JsonArray -> value.mapNotNull { it as? JsonObject }
        else -> error("Invalid OPDS collection")
    }

    private fun label(value: JsonElement?): String = when (value) {
        is JsonPrimitive -> value.string().orEmpty().take(400)
        is JsonObject -> value["zh"].string() ?: value["ja"].string()
            ?: value["en"].string() ?: value.values.firstNotNullOfOrNull { it.string() }.orEmpty()
        else -> ""
    }.take(400)

    private fun relations(link: JsonObject): List<String> = when (val rel = link["rel"]) {
        is JsonArray -> rel.mapNotNull { it.string() }
        else -> listOfNotNull(rel.string())
    }

    private fun link(base: HttpUrl, item: JsonObject, sameOrigin: Boolean, relation: String = ""): OpdsLink? {
        val raw = item.string("href")?.takeIf { it.isNotBlank() && it.length <= 4096 } ?: return null
        if (item["templated"]?.toString() == "true" || '{' in raw || '}' in raw) return null
        val target = base.resolve(raw) ?: return null
        if (!target.isHttps || target.username.isNotEmpty() || target.password.isNotEmpty()) return null
        if (sameOrigin && (target.host != base.host || target.port != base.port)) return null
        return OpdsLink(target.toString(), label(item["title"]), item.string("type").orEmpty().take(160), relation)
    }

    private fun navigation(base: HttpUrl, item: JsonObject): OpdsLink? {
        if (item.string("type")?.substringBefore(';')?.trim()?.lowercase() !in
            setOf("application/opds+json", "application/atom+xml")) return null
        return link(base, item, true)
    }

    private fun acquisition(base: HttpUrl, item: JsonObject): OpdsLink? {
        val relations = relations(item).filter { it == ACQUISITION || it.startsWith("$ACQUISITION/") }
        if (relations.isEmpty()) return null
        val properties = item["properties"] as? JsonObject
        val direct = relations.all { it == ACQUISITION || it == "$ACQUISITION/open-access" } &&
            item["properties"].let { it == null || (properties != null && properties.keys.none { key ->
                key in setOf("price", "indirectAcquisition", "availability", "holds", "copies", "encrypted")
            }) }
        // Non-direct links remain browser handoffs; the shared downloader must reject their relation.
        val relation = if (direct) relations.first() else "$ACQUISITION/unsupported"
        return link(base, item, false, relation)
    }

    private fun authors(value: JsonElement?): String {
        val items = if (value is JsonArray) value.take(20) else listOfNotNull(value)
        return items.mapNotNull { author ->
            when (author) {
                is JsonObject -> label(author["name"])
                else -> label(author)
            }.takeIf(String::isNotBlank)
        }.joinToString(", ").take(400)
    }

    /** Check nesting before passing untrusted input to the JSON decoder. */
    private fun checkDepth(input: String) {
        var depth = 0
        var quoted = false
        var escaped = false
        for (c in input) {
            if (quoted) {
                if (escaped) escaped = false
                else if (c == '\\') escaped = true
                else if (c == '"') quoted = false
            } else when (c) {
                '"' -> quoted = true
                '{', '[' -> { depth++; require(depth <= 32) { "OPDS JSON nesting limit" } }
                '}', ']' -> { depth--; require(depth >= 0) }
            }
        }
        require(depth == 0 && !quoted)
    }

    fun parse(raw: String, pageUrl: String): OpdsPage {
        require(raw.length <= MAX_CHARS)
        val base = OpdsCatalog.secureUrl(pageUrl)
        val input = raw.removePrefix("\uFEFF")
        checkDepth(input)
        val root = Json.parseToJsonElement(input) as? JsonObject ?: error("Expected OPDS object")
        val metadata = root["metadata"] as? JsonObject ?: error("Expected OPDS metadata")
        val title = label(metadata["title"])
        require(title.isNotBlank() && root.keys.any { it in setOf("navigation", "publications", "groups") }) { "Expected OPDS 2 catalog" }
        val entries = ArrayList<OpdsEntry>()
        fun append(collection: JsonObject) {
            val nav = collection.objects("navigation")
            val pubs = collection.objects("publications")
            require(nav.size + pubs.size <= MAX_ENTRIES && entries.size + nav.size + pubs.size <= MAX_ENTRIES)
            for (item in nav) {
                val target = navigation(base, item) ?: continue
                val name = target.title.takeIf(String::isNotBlank) ?: continue
                entries += OpdsEntry(name, "", target, emptyList())
            }
            for (item in pubs) {
                val info = item["metadata"] as? JsonObject ?: continue
                val name = label(info["title"]).takeIf(String::isNotBlank) ?: continue
                val links = item.objects("links").mapNotNull { acquisition(base, it) }.distinctBy { it.url to it.rel }.take(12)
                if (links.isNotEmpty()) entries += OpdsEntry(name, authors(info["author"]), null, links)
            }
        }
        append(root)
        val groups = root.objects("groups")
        require(groups.size <= MAX_GROUPS)
        for (group in groups) {
            val groupTitle = label((group["metadata"] as? JsonObject)?.get("title"))
            val self = group.objects("links").firstOrNull { "self" in relations(it) }?.let { navigation(base, it) }
            if (self != null && groupTitle.isNotBlank() && self.url != base.toString()) {
                require(entries.size < MAX_ENTRIES)
                entries += OpdsEntry(groupTitle, "", self, emptyList())
            } else append(group)
        }
        val next = root.objects("links").firstOrNull { "next" in relations(it) }?.let { navigation(base, it) }
        return OpdsPage(title, entries, next)
    }
}
