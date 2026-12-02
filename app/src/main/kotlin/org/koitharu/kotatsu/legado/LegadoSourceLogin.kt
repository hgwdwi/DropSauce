package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl

/** Resolves a source-provided login link without permitting cross-origin navigation. */
internal object LegadoSourceLogin {

    fun url(source: LegadoSourcePreflight.Inspection): HttpUrl? {
        val raw = (source.original["loginUrl"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        return resolve(source.url, raw)
    }

    fun resolve(sourceUrl: String, rawLoginUrl: String): HttpUrl? {
        if (rawLoginUrl.isBlank()) return null
        val origin = runCatching { LegadoUrl.parse(sourceUrl) }.getOrNull() ?: return null
        val target = LegadoUrl.resolve(origin, rawLoginUrl) ?: return null
        return target.takeIf { LegadoRedirectPolicy.isSameOrigin(origin, it) }
    }
}
