package org.koitharu.kotatsu.comic.source.adapter.customjson

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import org.koitharu.kotatsu.legado.LegadoRedirectPolicy
import org.koitharu.kotatsu.legado.LegadoUrl
import org.koitharu.kotatsu.legado.MangaJsonResponse
import org.koitharu.kotatsu.legado.MangaWorkshopSource

/** Separate JSON comic configuration; no arbitrary request or script fields. */
@Serializable
internal data class MangaJsonConfig(
    val schemaVersion: Int,
    val media: String,
    val name: String,
    val baseUrl: String,
    val searchEndpoint: String,
    val searchParameter: String,
    val search: ListFields,
    val chapters: ListFields,
    val pages: PageFields,
    val cdn: String = "",
    val searchMode: String = "query",
) {
    @Serializable
    data class ListFields(val rows: String, val title: String, val link: String, val format: String = "json",
        val groupRows: String? = null, val reverseGroups: Boolean = false, val reverseItems: Boolean = false,
        val idEndpoint: String? = null, val idParameter: String? = null,
        val idAttribute: String? = null, val extraIdField: String? = null, val extraIdParameter: String? = null,
        val parentIdParameter: String? = null, val carryIdParameter: String? = null,
        val titleAttribute: String? = null, val idPathPrefix: String? = null, val idPathSuffix: String? = null,
        val parentIdField: String? = null) {
        fun rules(): MangaJsonResponse.ListRules {
            require(format == "html" || (idAttribute == null && titleAttribute == null && idPathPrefix == null && idPathSuffix == null))
            return MangaJsonResponse.ListRules(rows, title, link, groupRows, reverseGroups, reverseItems,
                idEndpoint, idParameter, extraIdField, extraIdParameter, parentIdParameter, carryIdParameter, parentIdField)
        }
        fun htmlRules(): MangaWorkshopSource.ListRules? = when (format) {
            "json" -> null
            "html" -> {
                require(groupRows == null && !reverseGroups && !reverseItems && extraIdField == null && extraIdParameter == null &&
                    parentIdParameter == null && carryIdParameter == null && parentIdField == null) {
                    "Grouping, ordering and extra ID fields require JSON"
                }
                MangaWorkshopSource.validatedListRules(MangaWorkshopSource.ListRules(rows, title, link, idAttribute, idEndpoint, idParameter,
                    titleAttribute, idPathPrefix, idPathSuffix))
            }
            else -> error("Unsupported response format")
        }
    }

    @Serializable
    data class PageFields(val rows: String, val link: String? = null, val format: String = "json") {
        fun rules() = MangaJsonResponse.PageRules(rows, link)
        fun htmlRules(): MangaWorkshopSource.PageRules? = when (format) {
            "json" -> null
            "html" -> MangaWorkshopSource.validatedPageRules(MangaWorkshopSource.PageRules(rows, requireNotNull(link)))
            else -> error("Unsupported response format")
        }
    }

    fun base(): HttpUrl = LegadoUrl.parse(baseUrl)
    fun endpoint(): HttpUrl = LegadoUrl.resolve(base(), searchEndpoint) ?: error("Invalid search endpoint")
    fun imageCdn(): HttpUrl? = cdn.takeIf { it.isNotBlank() }?.let(LegadoUrl::parse)
    fun searchUrl(query: String): HttpUrl = MangaSearchRequest.build(base(), endpoint(), searchParameter, searchMode, query)
    fun searchPreview(query: String): String {
        val url = searchUrl(query)
        return if (searchMode == "form") "POST $url ($searchParameter)" else "GET $url"
    }

    fun validate(): MangaJsonConfig {
        require(schemaVersion == 1 && media == "manga-json")
        require(name.isNotBlank() && name.length <= 120 && name.none { it.isISOControl() })
        val origin = base()
        require(origin.isHttps && origin.encodedQuery == null && origin.fragment == null)
        require(origin.host != "example.invalid" && !origin.host.endsWith(".example.invalid"))
        val url = endpoint()
        require(url.isHttps && url.fragment == null && url.username.isEmpty() && url.password.isEmpty())
        require(LegadoRedirectPolicy.isSameOrigin(origin, url))
        MangaSearchRequest.validate(origin, url, searchParameter, searchMode)
        require(search.parentIdParameter == null && search.carryIdParameter == null && search.parentIdField == null) { "Parent ID mapping is chapter-only" }
        val searchHtml = search.htmlRules()
        if (searchHtml == null) MangaJsonResponse.validateEndpoint(origin, search.rules())
        else MangaWorkshopSource.validateIdEndpoint(origin, searchHtml)
        val chaptersHtml = chapters.htmlRules()
        if (chaptersHtml == null) MangaJsonResponse.validateEndpoint(origin, chapters.rules())
        else MangaWorkshopSource.validateIdEndpoint(origin, chaptersHtml)
        if (pages.htmlRules() == null) MangaJsonResponse.validate(pages.rules())
        imageCdn()?.let {
            require(it.isHttps && it.encodedPath == "/" && it.encodedQuery == null && it.fragment == null)
        }
        return this
    }

    companion object {
        const val MAX_BYTES = 16384

        fun readBounded(input: java.io.InputStream): String {
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(4096)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                require(output.size() <= MAX_BYTES - count) { "JSON source exceeds size limit" }
                output.write(buffer, 0, count)
            }
            val raw = Charsets.UTF_8.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                .decode(java.nio.ByteBuffer.wrap(output.toByteArray())).toString().removePrefix("\uFEFF")
            parse(raw)
            return raw
        }

        fun parse(raw: String): MangaJsonConfig {
            require(raw.length in 1..MAX_BYTES && raw.toByteArray(Charsets.UTF_8).size <= MAX_BYTES)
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
                    '{', '[' -> { depth++; require(depth <= 2) }
                    '}', ']' -> { depth--; require(depth >= 0) }
                }
            }
            require(!quoted && depth == 0)
            return Json.decodeFromString(serializer(), raw).validate()
        }
    }
}
