package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl
import org.koitharu.kotatsu.search.domain.SearchFailure

/**
 * Recognize an ordinary same-origin login link without implementing login.
 * Its path is a stop marker, never an instruction to authenticate or request it.
 * Server authorization, ordinary session cookies and existing origin rules are unchanged.
 */
internal class LegadoPublicLoginPolicy private constructor(private val login: HttpUrl) {

    fun checkRequest(url: HttpUrl) {
        if (LegadoRedirectPolicy.isSameOrigin(login, url) &&
            normalizedPath(login) == normalizedPath(url)) {
            throw LegadoSourceFailure(SearchFailure.AUTHENTICATION, "Login required or login page selected; source authentication is unsupported")
        }
    }

    fun checkStatus(status: Int) {
        if (status == 401 || status == 403) {
            throw LegadoSourceFailure(SearchFailure.fromHttp(status), "HTTP $status: source access denied; authentication is unsupported")
        }
    }

    companion object {
        private val literalPath = Regex("""/[A-Za-z0-9._~/-]+""")
        private fun normalizedPath(url: HttpUrl): String = url.encodedPath.trimEnd('/')

        fun parse(sourceUrl: String, value: JsonElement?): LegadoPublicLoginPolicy? {
            if (value == null || value is JsonNull) return null
            require(value is JsonPrimitive && value.isString) { "Expected literal login link" }
            val raw = value.content.trim()
            if (raw.isEmpty()) return null
            require(raw.length <= 2048 && raw.none { it.isWhitespace() || it.isISOControl() || it in "\\{}<>%@?#" }) {
                "Unsupported login link"
            }
            require((raw.startsWith("/") && !raw.startsWith("//")) ||
                raw.startsWith("https://", ignoreCase = true) || raw.startsWith("http://", ignoreCase = true)) {
                "Login link must be an absolute HTTP URL or a root-relative path"
            }
            val path = if (raw.startsWith("/")) raw else raw.substringAfter("://").substringAfter('/', "").let { "/$it" }
            require(literalPath.matches(path) && path.trimEnd('/').isNotEmpty() &&
                path.split('/').none { it == "." || it == ".." }) { "Ambiguous login path" }
            val origin = LegadoUrl.parse(sourceUrl)
            val target = LegadoUrl.resolve(origin, raw) ?: error("Invalid login link")
            require(LegadoRedirectPolicy.isSameOrigin(origin, target) &&
                target.encodedQuery == null && target.fragment == null &&
                literalPath.matches(target.encodedPath) && normalizedPath(target).isNotEmpty()) {
                "Login link must be a non-root path on the source origin"
            }
            return LegadoPublicLoginPolicy(target)
        }
    }
}
