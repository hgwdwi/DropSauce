package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl
import org.jsoup.Jsoup

/**
 * Offline parser and fixed endpoint map for the imported 再漫画 source.
 *
 * This adapter deliberately does not execute the source's JavaScript. Network transport,
 * source-scoped CookieJar policy and image delivery are separate responsibilities.
 */
internal object ZaiMangaSource {
    private const val MAX_SEARCH_HTML = 512 * 1024
    private const val MAX_JSON_BYTES = 512 * 1024
    private const val MAX_SEARCH_RESULTS = 200
    private const val MAX_VOLUMES = 300
    private const val MAX_CHAPTERS = 10000
    private val idPattern = Regex("[A-Za-z0-9_-]{1,128}")
    private val slugPattern = Regex(".+info.(\\w+)\\.html$")

    val base: HttpUrl = LegadoUrl.parse("https://manhua.zaimanhua.com/")

    data class SearchItem(
        val title: String,
        val url: String,
        val slug: String,
        val author: String?,
        val coverUrl: String?,
    )

    data class Work(
        val id: String,
        val title: String,
        val author: String?,
        val coverUrl: String?,
        val description: String?,
        val status: String?,
        val readerGroup: String?,
        val types: List<String>,
        val lastUpdateChapterName: String?,
    )

    sealed interface DirectoryItem {
        data class Volume(val title: String) : DirectoryItem
        data class Chapter(val title: String, val id: String) : DirectoryItem
    }

    data class ChapterPages(val comicId: String, val chapterId: String, val pages: List<String>)

    /** The original source uses /dynamic/{{key}}; the query is one encoded path segment. */
    fun searchUrl(query: String): HttpUrl {
        require(query.isNotBlank() && query.length <= 128 && query.none { it.isISOControl() })
        return base.newBuilder().addPathSegment("dynamic").addPathSegment(query).build()
    }

    /** Search HTML is parsed only; no JavaScript, WebView, remote script or DOM mutation runs. */
    fun searchItems(html: String, responseUrl: HttpUrl, cdn: HttpUrl? = null): List<SearchItem> {
        requireSameOrigin(responseUrl)
        require(html.length in 1..MAX_SEARCH_HTML)
        require(html.toByteArray(Charsets.UTF_8).size <= MAX_SEARCH_HTML)
        val document = Jsoup.parse(html, responseUrl.toString())
        val rows = document.select(".update_con li").ifEmpty { document.select("li.update_con") }
        require(rows.size <= MAX_SEARCH_RESULTS)
        return rows.map { row ->
            val titleNode = requireNotNull(row.selectFirst(".title")) { "Missing manga title" }
            val anchor = requireNotNull(titleNode.selectFirst("a[href]")) { "Missing manga detail link" }
            val title = cleanText(titleNode.text(), 300)
            val detail = LegadoUrl.resolve(responseUrl, anchor.attr("href"))
                ?: error("Invalid manga detail link")
            requireSameOrigin(detail)
            val slug = slugFromDetailUrl(detail.toString())
            val author = row.selectFirst(".auth")?.text()?.let { cleanOptionalText(it, 200) }
            val image = row.selectFirst("img[src], img[data-src]")
            val cover = image?.let {
                val raw = it.attr("data-src").ifBlank { it.attr("src") }
                if (raw.isBlank()) null else {
                    val url = LegadoUrl.resolve(responseUrl, raw) ?: error("Invalid cover URL")
                    requireImageOrigin(url, cdn)
                    url.toString()
                }
            }
            SearchItem(title, detail.toString(), slug, author, cover)
        }.also { items ->
            require(items.map { it.url }.distinct().size == items.size) { "Duplicate manga search results" }
        }
    }

    /** Extracts only the word-like slug accepted by the original source's detail URL rule. */
    fun slugFromDetailUrl(raw: String): String {
        val url = LegadoUrl.parse(raw)
        requireSameOrigin(url)
        return slugPattern.find(url.encodedPath)?.groupValues?.get(1)
            ?.takeIf(idPattern::matches) ?: error("Unsupported manga detail URL")
    }

    /** Fixed detail API: /api/v1/comic1/comic/detail?channel=%20pc&app_name=zmh&version=1.0.0&comic_py=... */
    fun detailUrl(slug: String): HttpUrl {
        require(idPattern.matches(slug))
        return api("api/v1/comic1/comic/detail")
            .addQueryParameter("channel", " pc")
            .addQueryParameter("app_name", "zmh")
            .addQueryParameter("version", "1.0.0")
            .addQueryParameter("comic_py", slug)
            .build()
    }

    /** Fixed chapter API: /api/v1/comic1/chapter/detail?channel=pc&app_name=zmh&version=1.0.0&comic_id=...&chapter_id=... */
    fun chapterUrl(comicId: String, chapterId: String): HttpUrl {
        require(idPattern.matches(comicId) && idPattern.matches(chapterId))
        return api("api/v1/comic1/chapter/detail")
            .addQueryParameter("channel", "pc")
            .addQueryParameter("app_name", "zmh")
            .addQueryParameter("version", "1.0.0")
            .addQueryParameter("comic_id", comicId)
            .addQueryParameter("chapter_id", chapterId)
            .build()
    }

    /** Parse the comicInfo object selected by the original source's $..comicInfo.* rules. */
    fun work(raw: String, responseUrl: HttpUrl, cdn: HttpUrl? = null): Work {
        requireSameOrigin(responseUrl)
        val root = parseJson(raw)
        val info = uniqueNamed(root, "comicInfo") as? JsonObject
            ?: error("Missing comicInfo object")
        val id = scalar(info["id"] ?: uniqueNamed(root, "id"), 128)
        val title = scalar(info["title"], 300)
        val author = optionalScalar(info["authorName"], 200)
        val cover = optionalUrl(info["cover"], responseUrl, cdn)
        val description = optionalScalar(info["description"], 12000)
        val status = optionalScalar(info["status"], 200)
        val readerGroup = optionalScalar(info["readerGroup"], 200)
        val types = stringList(info["types"], 32, 100)
        val last = optionalScalar(info["lastUpdateChapterName"], 300)
        return Work(id, title, author, cover, description, status, readerGroup, types, last)
    }

    /**
     * The source reverses volume groups and each volume's chapter array before presenting the TOC.
     * Keep volume rows explicit so the reader UI can render separators without inventing chapters.
     */
    fun directory(raw: String, responseUrl: HttpUrl): List<DirectoryItem> {
        requireSameOrigin(responseUrl)
        val root = parseJson(raw)
        val listedGroups = asArray(uniqueNamed(root, "chapterList"))
        // The original Legado rule resolves $..chapterList and then selects result[0].
        // Depending on the JSONPath wrapper, that result can be a one-element outer array.
        val groups = if (listedGroups.size == 1 && listedGroups.single() is JsonArray) {
            listedGroups.single() as JsonArray
        } else {
            listedGroups
        }
        require(groups.size in 1..MAX_VOLUMES)
        val result = ArrayList<DirectoryItem>()
        var chapterCount = 0
        for (groupElement in groups.asReversed()) {
            val group = groupElement as? JsonObject ?: error("Invalid chapter volume")
            val volumeTitle = scalar(group["title"], 300)
            val chapters = asArray(requireNotNull(group["data"]) { "Missing chapter volume data" })
            require(chapters.size <= MAX_CHAPTERS - chapterCount)
            result += DirectoryItem.Volume(volumeTitle)
            for (chapterElement in chapters.asReversed()) {
                val chapter = chapterElement as? JsonObject ?: error("Invalid chapter entry")
                val title = scalar(chapter["chapter_title"], 300)
                val id = scalar(chapter["chapter_id"], 128)
                require(idPattern.matches(id))
                result += DirectoryItem.Chapter(title, id)
                chapterCount++
            }
        }
        require(chapterCount in 1..MAX_CHAPTERS)
        return result
    }

    /** page_url is either a JSON string containing a URL array or an already-decoded array. */
    fun chapterPages(
        raw: String,
        responseUrl: HttpUrl,
        comicId: String,
        chapterId: String,
        cdn: HttpUrl? = null,
    ): ChapterPages {
        requireSameOrigin(responseUrl)
        require(idPattern.matches(comicId) && idPattern.matches(chapterId))
        val root = parseJson(raw)
        val pageValue = uniqueNamed(root, "page_url")
        val pageArray = when (pageValue) {
            is JsonArray -> pageValue
            is JsonPrimitive -> {
                require(pageValue.isString)
                parseJson(pageValue.content) as? JsonArray ?: error("page_url is not an array")
            }
            else -> error("Invalid page_url value")
        }
        val pages = MangaJsonResponse.pages(
            base,
            responseUrl,
            pageArray.toString(),
            MangaJsonResponse.PageRules("$"),
            cdn,
        )
        return ChapterPages(comicId, chapterId, pages)
    }

    private fun api(path: String): HttpUrl.Builder {
        require(path.matches(Regex("api/v1/comic1/[a-z]+/[a-z]+")))
        return base.newBuilder().addPathSegments(path)
    }

    private fun requireSameOrigin(url: HttpUrl) {
        require(url.isHttps && url.username.isEmpty() && url.password.isEmpty() &&
            LegadoRedirectPolicy.isSameOrigin(base, url))
    }

    private fun parseJson(raw: String): JsonElement {
        require(raw.length in 1..MAX_JSON_BYTES)
        require(raw.toByteArray(Charsets.UTF_8).size <= MAX_JSON_BYTES)
        var depth = 0
        var quoted = false
        var escaped = false
        for (char in raw) {
            if (quoted) {
                if (escaped) escaped = false
                else if (char == '\\') escaped = true
                else if (char == '"') quoted = false
            } else when (char) {
                '"' -> quoted = true
                '{', '[' -> { depth++; require(depth <= 32) { "JSON depth limit" } }
                '}', ']' -> { depth--; require(depth >= 0) }
            }
        }
        require(depth == 0 && !quoted)
        return Json.parseToJsonElement(raw)
    }

    private fun uniqueNamed(root: JsonElement, name: String): JsonElement {
        val matches = ArrayList<JsonElement>(2)
        fun visit(value: JsonElement, depth: Int) {
            require(depth <= 32)
            when (value) {
                is JsonObject -> value.forEach { (key, child) ->
                    if (key == name) {
                        matches += child
                        require(matches.size <= 1) { "Ambiguous JSON property: $name" }
                    }
                    visit(child, depth + 1)
                }
                is JsonArray -> value.forEach { visit(it, depth + 1) }
                else -> Unit
            }
        }
        visit(root, 0)
        return matches.singleOrNull() ?: error("Missing JSON property: $name")
    }

    private fun asArray(value: JsonElement): JsonArray = when (value) {
        is JsonArray -> value
        is JsonPrimitive -> {
            require(value.isString)
            parseJson(value.content) as? JsonArray ?: error("Expected JSON array")
        }
        else -> error("Expected JSON array")
    }

    private fun scalar(value: JsonElement?, max: Int): String {
        val primitive = value as? JsonPrimitive ?: error("Expected scalar string")
        require(primitive.isString || primitive.content.matches(Regex("-?(0|[1-9][0-9]*)")))
        return cleanText(primitive.content, max)
    }

    private fun optionalScalar(value: JsonElement?, max: Int): String? {
        if (value == null || value.toString() == "null") return null
        return scalar(value, max)
    }

    private fun optionalUrl(value: JsonElement?, responseUrl: HttpUrl, cdn: HttpUrl?): String? {
        val raw = optionalScalar(value, 4096) ?: return null
        val url = LegadoUrl.resolve(responseUrl, raw) ?: error("Invalid metadata image URL")
        requireImageOrigin(url, cdn)
        return url.toString()
    }

    private fun requireImageOrigin(url: HttpUrl, cdn: HttpUrl?) {
        require(url.isHttps && url.username.isEmpty() && url.password.isEmpty())
        require(LegadoRedirectPolicy.isSameOrigin(base, url) ||
            (cdn != null && cdn.isHttps && cdn.username.isEmpty() && cdn.password.isEmpty() &&
                cdn.encodedPath == "/" && cdn.encodedQuery == null && cdn.fragment == null &&
                LegadoRedirectPolicy.isSameOrigin(cdn, url)))
    }

    private fun stringList(value: JsonElement?, maxItems: Int, maxChars: Int): List<String> {
        if (value == null || value.toString() == "null") return emptyList()
        val elements = when (value) {
            is JsonArray -> value.toList()
            is JsonPrimitive -> {
                require(value.isString)
                value.content.split('/')
                    .filter { it.isNotBlank() }
                    .map(::JsonPrimitive)
            }
            else -> error("Invalid tag list")
        }
        require(elements.size <= maxItems)
        return elements.map { scalar(it, maxChars) }
    }

    private fun cleanText(raw: String, max: Int): String {
        val value = raw.trim()
        require(value.isNotBlank() && value.length <= max && value.none { it.isISOControl() })
        return value
    }

    private fun cleanOptionalText(raw: String, max: Int): String? =
        raw.trim().takeIf { it.isNotBlank() }?.let { cleanText(it, max) }
}
