package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Local offline report. Never serializes source values, URLs, names or exceptions. */
internal object LegadoMangaCompatibilityAudit {
    const val MAX_BYTES = 4 * 1024 * 1024
    const val MAX_RECORDS = 2000

    fun inspect(raw: String): JsonObject {
        require(raw.toByteArray(Charsets.UTF_8).size in 1..MAX_BYTES)
        val root = Json.parseToJsonElement(raw.removePrefix("\uFEFF"))
        val items = when (root) {
            is JsonObject -> listOf(root)
            is JsonArray -> root.map { requireNotNull(it as? JsonObject) }
            else -> error("Expected source object or array")
        }
        require(items.size in 1..MAX_RECORDS)
        val rows = items.mapIndexedNotNull { index, item ->
            val kind = LegadoMediaClassification.classify(item)
            if (kind != LegadoMediaClassification.Kind.MANGA &&
                kind != LegadoMediaClassification.Kind.MANGA_REVIEW) return@mapIndexedNotNull null
            val codes = LegadoStaticMangaConverter.blockers(item)
            JsonObject(mapOf(
                "sourceOrdinal" to JsonPrimitive(index + 1),
                "media" to JsonPrimitive(if (kind == LegadoMediaClassification.Kind.MANGA)
                    "explicit_manga" else "group_review"),
                "staticConvertible" to JsonPrimitive(codes.isEmpty()),
                "blockers" to JsonArray(codes.map { JsonPrimitive(it) }),
            ))
        }
        val convertible = rows.count { it["staticConvertible"] == JsonPrimitive(true) }
        return JsonObject(mapOf(
            "schemaVersion" to JsonPrimitive(1),
            "sourceCount" to JsonPrimitive(items.size),
            "candidateCount" to JsonPrimitive(rows.size),
            "staticConvertibleCount" to JsonPrimitive(convertible),
            "blockedCount" to JsonPrimitive(rows.size - convertible),
            "liveReadingVerified" to JsonPrimitive(false),
            "rows" to JsonArray(rows),
        ))
    }
}
