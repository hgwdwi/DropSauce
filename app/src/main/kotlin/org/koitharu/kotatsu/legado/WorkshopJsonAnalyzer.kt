package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.*

/** Offline structural hints only. Never fetches URLs or returns sample values. */
internal object WorkshopJsonAnalyzer {
    const val MAX_SAMPLE = 65536
    private const val MAX_ARRAYS = 12
    private const val MAX_FIELDS = 32
    private const val MAX_VISITS = 12000
    private val property = Regex("[A-Za-z_][A-Za-z0-9_-]{0,63}")
    private val id = Regex("[A-Za-z0-9_-]{1,128}")
    private val integer = Regex("-?(0|[1-9][0-9]*)")

    data class Candidate(
        val rows: String,
        val count: Int,
        val titleFields: List<String>,
        val linkFields: List<String>,
        val idFields: List<String>,
        val bodyFields: List<String>,
        val scalarLinks: Boolean,
    ) {
        /** Only field-path hints. No URL origin, endpoint or response validity is inferred. */
        fun listDraft(): String? {
            val title = titleFields.firstOrNull() ?: return null
            val link = linkFields.firstOrNull() ?: return null
            MangaJsonResponse.validate(MangaJsonResponse.ListRules(rows, title, link))
            return buildJsonObject { put("rows", rows); put("title", title); put("link", link) }.toString()
        }
        fun pageDraft(): String? {
            val link = if (scalarLinks) null else linkFields.firstOrNull() ?: return null
            MangaJsonResponse.validate(MangaJsonResponse.PageRules(rows, link))
            return buildJsonObject { put("rows", rows); link?.let { put("link", it) } }.toString()
        }
    }
    data class Report(val arrays: List<Candidate>, val bodyFields: List<String>) {
        fun json(): String = buildJsonObject {
            put("arrays", buildJsonArray {
                arrays.forEach { candidate ->
                    add(buildJsonObject {
                        put("rows", candidate.rows)
                        put("count", candidate.count)
                        put("titleFields", JsonArray(candidate.titleFields.map { JsonPrimitive(it) }))
                        put("linkFields", JsonArray(candidate.linkFields.map { JsonPrimitive(it) }))
                        put("idFields", JsonArray(candidate.idFields.map { JsonPrimitive(it) }))
                        put("bodyFields", JsonArray(candidate.bodyFields.map { JsonPrimitive(it) }))
                        put("scalarLinks", candidate.scalarLinks)
                    })
                }
            })
            put("bodyFields", JsonArray(bodyFields.map { JsonPrimitive(it) }))
        }.toString()
    }

    private class Budget {
        private var visits = 0
        fun visit() { require(++visits <= MAX_VISITS) { "JSON analysis budget exceeded" } }
    }

    private fun parse(raw: String): JsonElement {
        require(raw.length in 1..MAX_SAMPLE && raw.toByteArray(Charsets.UTF_8).size <= MAX_SAMPLE)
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
                '{', '[' -> { depth++; require(depth <= 24) }
                '}', ']' -> { depth--; require(depth >= 0) }
            }
        }
        require(!quoted && depth == 0)
        return Json.parseToJsonElement(raw.removePrefix("\uFEFF"))
    }

    private fun fields(node: JsonElement, budget: Budget): Map<String, JsonPrimitive> {
        val result = linkedMapOf<String, JsonPrimitive>()
        fun walk(value: JsonElement, path: List<String>) {
            budget.visit()
            when (value) {
                is JsonObject -> if (path.size < 12) {
                    value.entries.sortedBy { it.key }.forEach { (key, child) ->
                        if (property.matches(key)) walk(child, path + key)
                    }
                }
                is JsonPrimitive -> if (value != JsonNull && path.isNotEmpty()) {
                    val key = path.joinToString(".")
                    if (key.length <= 512) result[key] = value
                }
                else -> Unit
            }
        }
        walk(node, emptyList())
        return result
    }

    private fun link(p: JsonPrimitive): Boolean {
        val s = p.content
        return p.isString && s.length in 1..4096 && s.none { it.isWhitespace() || it.isISOControl() } &&
            (s.startsWith("https://") || (s.startsWith("/") && !s.startsWith("//")))
    }
    private fun identifier(p: JsonPrimitive): Boolean =
        id.matches(p.content) && (p.isString || integer.matches(p.content))
    private fun title(p: JsonPrimitive): Boolean =
        p.isString && p.content.trim().length in 1..300 && !link(p) &&
            p.content.none { it.isISOControl() }
    private fun body(p: JsonPrimitive): Boolean =
        p.isString && p.content.trim().length >= 80 && !link(p)
    private fun preferred(paths: List<String>, tokens: Set<String>): List<String> =
        paths.sortedWith(compareByDescending<String> {
            it.substringAfterLast('.').lowercase(java.util.Locale.ROOT) in tokens
        }.thenBy { it }).take(MAX_FIELDS)

    fun analyze(raw: String): Report {
        val root = parse(raw)
        val budget = Budget()
        val candidates = ArrayList<Candidate>()
        fun visit(node: JsonElement, path: List<String>) {
            budget.visit()
            when (node) {
                is JsonObject -> if (path.size < 12) {
                    node.entries.sortedBy { it.key }.forEach { (key, child) ->
                        if (property.matches(key)) visit(child, path + key)
                    }
                }
                is JsonArray -> {
                    val rows = if (path.isEmpty()) "$" else path.joinToString(".")
                    if (rows.length > 512 || node.isEmpty() || node.size > MangaWorkshopSource.MAX_PAGES ||
                        candidates.size >= MAX_ARRAYS) return
                    if (node.all { it is JsonPrimitive && link(it) }) {
                        MangaJsonResponse.validate(MangaJsonResponse.PageRules(rows))
                        candidates.add(Candidate(rows, node.size, emptyList(), emptyList(),
                            emptyList(), emptyList(), true))
                    } else if (node.all { it is JsonObject }) {
                        val maps = node.map { fields(it, budget) }
                        val common = maps.first().keys.filter { key -> maps.all { key in it } }
                        fun matching(test: (JsonPrimitive) -> Boolean): List<String> =
                            common.filter { key -> maps.all { test(it.getValue(key)) } }
                        val titles = preferred(matching(::title), setOf("title","name","chapter_title","chaptername","bookname"))
                        val links = preferred(matching(::link), setOf("url","link","href","page_url","image","src"))
                        val ids = preferred(matching(::identifier), setOf("id","book_id","chapter_id","comic_id"))
                        val bodies = preferred(matching(::body), setOf("content","body","text","html"))
                        if (titles.isNotEmpty() || links.isNotEmpty() || ids.isNotEmpty() || bodies.isNotEmpty()) {
                            candidates.add(Candidate(rows, node.size, titles, links, ids, bodies, false))
                        }
                    }
                }
                else -> Unit
            }
        }
        visit(root, emptyList())
        val bodies = preferred(fields(root, budget).filterValues(::body).keys.toList(),
            setOf("content","body","text","html"))
        return Report(candidates, bodies)
    }
}
