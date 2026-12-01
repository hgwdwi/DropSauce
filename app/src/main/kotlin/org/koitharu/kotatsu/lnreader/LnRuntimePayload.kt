package org.koitharu.kotatsu.lnreader

import org.json.JSONArray
import org.json.JSONObject
import org.koitharu.kotatsu.lnreader.js.JsException

/** Keep malformed results distinct from a legitimately empty list. Do not log source payloads. */
internal object LnRuntimePayload {
    fun details(value: Any?, operation: String): JSONObject =
        value as? JSONObject ?: throw JsException("$operation returned an invalid object")

    fun rows(value: Any?, operation: String): List<JSONObject> {
        val array = value as? JSONArray ?: throw JsException("$operation returned an invalid list")
        return (0 until array.length()).map { index ->
            val row = array.optJSONObject(index)
                ?: throw JsException("$operation returned an invalid item at index $index")
            val path = row.opt("path") as? String
            if (path.isNullOrBlank()) throw JsException("$operation returned an item without a path at index $index")
            row
        }
    }

    fun chapter(value: Any?): String =
        (value as? String)?.takeIf { it.isNotBlank() }
            ?: throw JsException("parseChapter returned no readable HTML")
}
