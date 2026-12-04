package org.koitharu.kotatsu.comic.source.adapter.customjson

import okhttp3.HttpUrl
import okhttp3.FormBody
import org.koitharu.kotatsu.legado.LegadoRedirectPolicy

/** Explicit query, path and form search shapes, without arbitrary template evaluation. */
internal object MangaSearchRequest {
    fun validate(base: HttpUrl, endpoint: HttpUrl, parameter: String, mode: String) {
        require(base.isHttps && endpoint.isHttps && endpoint.fragment == null &&
            endpoint.username.isEmpty() && endpoint.password.isEmpty())
        require(LegadoRedirectPolicy.isSameOrigin(base, endpoint))
        when (mode) {
            "query", "form" -> {
                require(parameter.matches(Regex("[A-Za-z_][A-Za-z0-9_-]{0,63}")))
                require(parameter !in endpoint.queryParameterNames)
            }
            "path" -> {
                require(parameter.isEmpty()) { "Path mode cannot specify a query parameter" }
                require(endpoint.encodedPath.endsWith("/")) { "Path endpoint must end with a slash" }
                require(endpoint.encodedQuery == null) { "Path endpoint cannot contain a query" }
            }
            else -> error("Unsupported search request mode")
        }
    }

    fun build(base: HttpUrl, endpoint: HttpUrl, parameter: String, mode: String, query: String): HttpUrl {
        validate(base, endpoint, parameter, mode)
        require(query.isNotBlank() && query.length <= 256 && query.none { it.isISOControl() })
        val result = when (mode) {
            "query" -> endpoint.newBuilder().addQueryParameter(parameter, query).build()
            "form" -> endpoint
            "path" -> {
                // Reject traversal and separators that could be normalized by a remote server.
                require(query.trim() !in setOf(".", "..") && query.none { it in "/\\%" })
                endpoint.newBuilder().addPathSegment(query).build()
            }
            else -> error("Unsupported search request mode")
        }
        require(LegadoRedirectPolicy.isSameOrigin(base, result))
        if (mode == "path") require(result.encodedPath.startsWith(endpoint.encodedPath))
        return result
    }

    fun form(base: HttpUrl, endpoint: HttpUrl, parameter: String, query: String): FormBody {
        build(base, endpoint, parameter, "form", query)
        return FormBody.Builder().add(parameter, query).build()
    }
}
