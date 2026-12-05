package org.koitharu.kotatsu.comic.source.adapter.customjson

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Suggests static JSON property paths from a user-supplied response sample.
 * This is heuristic assistance only: the user must review every suggestion.
 */
internal object MangaJsonSampleAnalyzer {
    private const val MAX_BYTES = 256 * 1024
    private const val MAX_DEPTH = 12
    private const val MAX_NODES = 2_000
    private const val MAX_ROWS = 200

    data class Suggestion(
        val rowsPath: String,
        val titlePath: String?,
        val linkPath: String?,
        val confidence: Int,
        val sampleCount: Int,
        val reason: String,
    )

    fun analyze(raw: String, mode: Mode): List<Suggestion> {
        require(raw.isNotBlank() && raw.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) {
            "样本必须为 1..256 KiB"
        }
        val root = Json.parseToJsonElement(raw)
        val candidates = ArrayList<Suggestion>()
        var visited = 0

        fun walk(element: JsonElement, path: String, depth: Int) {
            if (++visited > MAX_NODES || depth > MAX_DEPTH) return
            when (element) {
                is JsonObject -> element.forEach { (key, value) ->
                    if (isSafeProperty(key)) {
                        val next = if (path.isEmpty()) key else "$path.$key"
                        walk(value, next, depth + 1)
                    }
                }
                is JsonArray -> {
                    val rows = element.take(MAX_ROWS)
                    if (rows.isNotEmpty()) {
                        val first = rows.first()
                        if (mode == Mode.PAGES && first is JsonPrimitive && first.isString) {
                            val valid = rows.count { it is JsonPrimitive && it.isString && it.content.startsWith("https://") }
                            if (valid > 0) candidates += Suggestion(
                                rowsPath = path.ifEmpty { "$" },
                                titlePath = null,
                                linkPath = null,
                                confidence = (55 + valid * 5 / rows.size).coerceAtMost(85),
                                sampleCount = rows.size,
                                reason = "数组元素为 HTTPS 图片链接字符串",
                            )
                        } else if (first is JsonObject) {
                            val keys = first.keys.filter(::isSafeProperty)
                            val title = keys.firstOrNull { key -> titleKeys.any { it.equals(key, true) } }
                            val link = keys.firstOrNull { key ->
                                (if (mode == Mode.PAGES) imageKeys else linkKeys).any { it.equals(key, true) }
                            }
                            val titleMatches = if (title == null) 0 else rows.count { row ->
                                (row as? JsonObject)?.get(title)?.let(::isNonEmptyString) == true
                            }
                            val linkMatches = if (link == null) 0 else rows.count { row ->
                                (row as? JsonObject)?.get(link)?.let(::isHttpsOrRelativeString) == true
                            }
                            if (link != null && linkMatches > 0) {
                                val score = (45 + (if (title != null) 15 else 0) +
                                    (linkMatches * 25 / rows.size) + (titleMatches * 15 / rows.size)).coerceAtMost(95)
                                candidates += Suggestion(
                                    rowsPath = path.ifEmpty { "$" },
                                    titlePath = title,
                                    linkPath = link,
                                    confidence = score,
                                    sampleCount = rows.size,
                                    reason = if (title != null) "检测到标题字段和链接字段" else "检测到链接字段；标题字段需手动指定",
                                )
                            }
                        }
                    }
                    element.forEachIndexed { index, child ->
                        if (index < MAX_ROWS && child is JsonObject) {
                            // Continue searching nested structures without exposing array indexes as paths.
                            walk(child, path, depth + 1)
                        }
                    }
                }
                else -> Unit
            }
        }

        walk(root, "", 0)
        return candidates.distinctBy { Triple(it.rowsPath, it.titlePath, it.linkPath) }
            .sortedByDescending { it.confidence }
            .take(20)
    }

    private fun isSafeProperty(value: String): Boolean =
        value.matches(Regex("[A-Za-z_][A-Za-z0-9_-]{0,63}"))

    private fun isNonEmptyString(value: JsonElement): Boolean =
        (value as? JsonPrimitive)?.let { it.isString && it.content.isNotBlank() } == true

    private fun isHttpsOrRelativeString(value: JsonElement): Boolean =
        (value as? JsonPrimitive)?.let {
            it.isString && it.content.isNotBlank() &&
                (it.content.startsWith("https://") ||
                    (it.content.startsWith("/") && !it.content.startsWith("//")) ||
                    (!it.content.startsWith("//") && !it.content.contains(":") &&
                        !it.content.contains("\\") && !it.content.startsWith("#")))
        } == true

    enum class Mode { WORKS, CHAPTERS, PAGES }

    private val titleKeys = listOf("title", "name", "bookName", "comicName", "chapterName", "label")
    private val linkKeys = listOf("url", "link", "href", "detailUrl", "path", "chapterUrl")
    private val imageKeys = listOf("url", "src", "image", "imageUrl", "img", "original", "content")
}
