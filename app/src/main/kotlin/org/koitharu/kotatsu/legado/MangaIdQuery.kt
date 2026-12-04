package org.koitharu.kotatsu.legado

import okhttp3.HttpUrl

/** Fixed same-origin endpoint with one or two opaque identifier parameters. */
internal object MangaIdQuery {
    private val parameterPattern = Regex("[A-Za-z_][A-Za-z0-9_-]{0,63}")
    private val idPattern = Regex("[A-Za-z0-9_-]{1,128}")

    fun endpoint(base: HttpUrl, raw: String, parameters: List<String>): HttpUrl {
        require(raw.length in 1..2048 && raw.startsWith("/") && !raw.startsWith("//"))
        require(raw.none { it.isISOControl() || it in "\\{}<>" })
        require(parameters.size in 1..2 && parameters.distinct().size == parameters.size &&
            parameters.all(parameterPattern::matches))
        val url = LegadoUrl.resolve(base, raw) ?: error("Invalid ID endpoint")
        require(url.isHttps && url.fragment == null && url.username.isEmpty() && url.password.isEmpty())
        require(LegadoRedirectPolicy.isSameOrigin(base, url))
        require(parameters.none { it in url.queryParameterNames })
        return url
    }

    /** Read exactly one declared ID from the current, already validated document URL. */
    fun carriedId(document: HttpUrl, parameter: String): String {
        require(parameterPattern.matches(parameter))
        val values = document.queryParameterValues(parameter)
        require(values.size == 1) { "Missing or ambiguous parent ID" }
        val value = requireNotNull(values.single())
        require(idPattern.matches(value)) { "Invalid parent ID" }
        return value
    }

    fun build(endpoint: HttpUrl, fields: List<Pair<String, String>>): String {
        require(fields.size in 1..2 && fields.map { it.first }.distinct().size == fields.size)
        val builder = endpoint.newBuilder()
        fields.forEach { (parameter, id) ->
            require(parameterPattern.matches(parameter) && parameter !in endpoint.queryParameterNames)
            require(idPattern.matches(id))
            builder.addQueryParameter(parameter, id)
        }
        return builder.build().toString()
    }
}
