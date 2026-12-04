package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/**
 * Literal subset of the Legado book name/author update permission.
 * Missing/empty values preserve DropSauce's historical detail refresh behavior.
 * Explicit false prevents replacing an existing nonblank identity.
 * No expressions, JavaScript or truthiness coercion are supported.
 */
internal object LegadoDetailRenamePolicy {
    fun parse(value: JsonElement?): Boolean {
        if (value == null || value is JsonNull) return true
        require(value is JsonPrimitive) { "Expected literal rename permission" }
        val literal = value.content.trim()
        if (value.isString && literal.isEmpty()) return true
        return when (literal) {
            "true", "1" -> true
            "false", "0" -> false
            else -> error("Unsupported rename permission")
        }
    }

    fun merge(existing: String?, extracted: String?, allowRename: Boolean): String? {
        if (!allowRename && !existing.isNullOrBlank()) return existing
        return extracted?.takeIf { it.isNotBlank() } ?: existing
    }
}
