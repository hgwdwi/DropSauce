package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import okhttp3.CookieJar
import java.io.File

/** Preserves Legado's source-level automatic CookieJar toggle. */
internal object LegadoCookiePolicy {

    /** Missing/null keeps the legacy default; only explicit Boolean false disables the jar. */
    fun isEnabled(source: JsonObject): Boolean {
        val value = source["enabledCookieJar"] ?: return true
        if (value == JsonNull) return true
        return (value as? JsonPrimitive)?.booleanOrNull ?: true
    }

    /** Null means the caller must use CookieJar.NO_COOKIES, not an empty mutable jar. */
    fun createJar(source: JsonObject, directory: File?, sourceUrl: String): LegadoCookieJar? {
        if (!isEnabled(source)) return null
        return directory?.let { LegadoCookieJar.forSource(it, sourceUrl) } ?: LegadoCookieJar()
    }

    fun clientJar(sourceJar: LegadoCookieJar?): CookieJar = sourceJar ?: CookieJar.NO_COOKIES
}
