package org.koitharu.kotatsu.comic.source.adapter.dumanwu

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.koitharu.kotatsu.legado.LegadoRedirectPolicy
import org.koitharu.kotatsu.legado.LegadoUrl
import okhttp3.HttpUrl
import org.jsoup.Jsoup

/** Native, JavaScript-free parser for the user's imported 读漫屋 rule. */
internal object DumanwuSource {
    private const val MAX_HTML_CHARS = 1024 * 1024
    private const val MAX_JSON_CHARS = 512 * 1024
    private const val MAX_SEARCH_RESULTS = 200
    private const val MAX_CHAPTERS = 10000
    private const val MAX_PAGES = 10000
    private const val ORIGINAL_SOURCE_HOST = "xn--ogt125bh6u.luoyacheng.ip-ddns.com"
    private val hostPattern = Regex("^(?:[a-z0-9-]+\\.)*dumanwu[0-9]*\\.com$", RegexOption.IGNORE_CASE)
    private val idPattern = Regex("[A-Za-z0-9_-]{1,128}")

    val defaultBase: HttpUrl = parseBase("https://读漫屋.luoyacheng.ip-ddns.com/")

    data class SearchItem(
        val title: String,
        val url: String,
        val coverUrl: String?,
        val lastChapter: String?,
    )

    data class WorkInfo(
        val id: String,
        val title: String,
        val author: String?,
        val coverUrl: String?,
        val description: String?,
        val tags: String?,
    )

    data class ChapterDirectory(
        val workId: String,
        val chapters: List<Pair<String, String>>,
        val hasMore: Boolean,
    )

    fun parseBase(raw: String): HttpUrl {
        require(raw.length in 1..2048 && raw.none { it.isISOControl() })
        val url = LegadoUrl.parse(raw.trim())
        require(url.isHttps && url.username.isEmpty() && url.password.isEmpty())
        require(url.encodedPath == "/" && url.encodedQuery == null && url.fragment == null)
        require(isAllowedHost(url.host)) { "Only the imported 读漫屋 host or dumanwu.com mirror domains are supported" }
        return url
    }

    fun isAllowedHost(host: String): Boolean =
        host.equals(ORIGINAL_SOURCE_HOST, ignoreCase = true) || hostPattern.matches(host)

    fun searchUrl(base: HttpUrl): HttpUrl = base.newBuilder().addPathSegment("s").build()

    fun moreChaptersUrl(base: HttpUrl): HttpUrl = base.newBuilder().addPathSegment("morechapter").build()

    fun searchItems(html: String, responseUrl: HttpUrl, base: HttpUrl): List<SearchItem> {
        requireSiteOrigin(responseUrl, base)
        require(html.length in 1..MAX_HTML_CHARS)
        val document = Jsoup.parse(html, responseUrl.toString())
        val rows = document.select(".item-data .itemnar")
        require(rows.size <= MAX_SEARCH_RESULTS)
        val items = rows.mapNotNull { row ->
            val image = row.selectFirst("img") ?: return@mapNotNull null
            val anchor = row.selectFirst("a:has(img)[href]")
                ?: row.selectFirst("a[href]") ?: return@mapNotNull null
            val title = cleanText(image.attr("alt").ifBlank { anchor.text() }, 300)
            val detail = LegadoUrl.resolve(responseUrl, anchor.attr("href"))
                ?: error("Invalid 读漫屋 detail URL")
            requireSiteOrigin(detail, base)
            val coverRaw = image.attr("data-src").ifBlank { image.attr("src") }
            val cover = coverRaw.takeIf { it.isNotBlank() }?.let { resolveImage(responseUrl, it, base).toString() }
            val lastChapter = (row.selectFirst("img ~ span") ?: row.selectFirst("span"))
                ?.text()?.let { cleanOptionalText(it, 200) }
            SearchItem(title, detail.toString(), cover, lastChapter)
        }
        return items.distinctBy { it.url }
    }

    fun workInfo(html: String, detailUrl: HttpUrl, base: HttpUrl): WorkInfo {
        requireSiteOrigin(detailUrl, base)
        require(html.length in 1..MAX_HTML_CHARS)
        val document = Jsoup.parse(html, detailUrl.toString())
        val metaUrl = document.selectFirst("meta[property=og:url]")?.attr("content")
            ?.takeIf { it.isNotBlank() }
            ?.let { LegadoUrl.resolve(detailUrl, it) }
        val idUrl = metaUrl ?: detailUrl
        requireSiteOrigin(idUrl, base)
        val id = idUrl.encodedPath.trim('/').split('/').firstOrNull().orEmpty()
        require(idPattern.matches(id)) { "Invalid 读漫屋 work ID" }

        val coverNode = document.selectFirst(".himg img")
        val title = cleanText(
            coverNode?.attr("title").orEmpty().ifBlank {
                document.selectFirst("h1")?.text().orEmpty()
            },
            300,
        )
        val coverRaw = coverNode?.attr("data-src").orEmpty().ifBlank { coverNode?.attr("src").orEmpty() }
        val cover = coverRaw.takeIf { it.isNotBlank() }?.let {
            resolveImage(detailUrl, it, base).toString()
        }
        val authorNode = document.select("span").firstOrNull {
            it.ownText().trim().matches(Regex("^作\\s*者.*"))
        }
        val author = authorNode?.text()?.replace(Regex("^作\\s*者[\\s：:]*"), "")
            ?.let { cleanOptionalText(it, 200) }
        val description = document.selectFirst(".detinfo .content")?.text()
            ?.let { cleanOptionalText(it, 12000) }
        val tagsNode = document.select("span").firstOrNull {
            it.ownText().trim().matches(Regex("^标\\s*签.*"))
        }
        val tags = tagsNode?.text()?.replace(Regex("^标\\s*签[\\s：:]*"), "")
            ?.let { cleanOptionalText(it, 1000) }
        return WorkInfo(id, title, author, cover, description, tags)
    }

    fun chapterDirectory(html: String, detailUrl: HttpUrl, base: HttpUrl): ChapterDirectory {
        requireSiteOrigin(detailUrl, base)
        require(html.length in 1..MAX_HTML_CHARS)
        val info = workInfo(html, detailUrl, base)
        val document = Jsoup.parse(html, detailUrl.toString())
        val anchors = document.select(".chapterlistload ul a[href]")
            .ifEmpty { document.select(".chapterlistload a[href]") }
        val chapters = anchors.mapNotNull { anchor ->
            val href = anchor.attr("href")
            val url = LegadoUrl.resolve(detailUrl, href) ?: error("Invalid chapter URL")
            requireSiteOrigin(url, base)
            val parts = url.encodedPath.trim('/').split('/')
            require(parts.size == 2 && parts[0] == info.id && parts[1].endsWith(".html"))
            val title = cleanText(anchor.selectFirst("li")?.text().orEmpty().ifBlank { anchor.text() }, 300)
            title to url.toString()
        }.distinctBy { it.second }
        require(chapters.size <= MAX_CHAPTERS)
        return ChapterDirectory(
            workId = info.id,
            chapters = chapters,
            hasMore = document.selectFirst(".chaplist-more") != null,
        )
    }

    fun moreChapters(raw: String, workId: String, base: HttpUrl): List<Pair<String, String>> {
        require(idPattern.matches(workId))
        require(raw.length in 1..MAX_JSON_CHARS)
        val root = Json.parseToJsonElement(raw) as? JsonObject ?: error("Invalid morechapter response")
        val code = scalar(root["code"], 20)
        require(code == "200") { "读漫屋 did not return a complete chapter list" }
        val data = root["data"] as? JsonArray ?: error("Missing morechapter data")
        require(data.size <= MAX_CHAPTERS)
        return data.map { element ->
            val chapter = element as? JsonObject ?: error("Invalid morechapter item")
            val id = scalar(chapter["chapterid"], 128)
            require(idPattern.matches(id))
            val title = cleanText(scalar(chapter["chaptername"], 300), 300)
            val url = base.newBuilder()
                .addPathSegment(workId)
                .addPathSegment("$id.html")
                .build()
            title to url.toString()
        }.distinctBy { it.second }
    }

    fun pageUrls(html: String, chapterUrl: HttpUrl, base: HttpUrl): List<String> {
        requireSiteOrigin(chapterUrl, base)
        require(html.length in 1..MAX_HTML_CHARS)
        val document = Jsoup.parse(html, chapterUrl.toString())
        val images = document.select(".main_img img")
        require(images.size in 1..MAX_PAGES)
        return images.mapNotNull { image ->
            val raw = sequenceOf(
                image.attr("data-src"),
                image.attr("data-original"),
                image.attr("data-lazy-src"),
                image.attr("src"),
            ).firstOrNull { it.isNotBlank() && !it.startsWith("data:", ignoreCase = true) }
                ?: return@mapNotNull null
            resolveImage(chapterUrl, raw, base).toString()
        }.distinct().also { require(it.isNotEmpty()) { "No comic images found in .main_img" } }
    }

    fun requireSiteOrigin(url: HttpUrl, base: HttpUrl) {
        require(url.isHttps && url.username.isEmpty() && url.password.isEmpty() && url.fragment == null)
        require(LegadoRedirectPolicy.isSameOrigin(base, url))
    }

    private fun resolveImage(responseUrl: HttpUrl, raw: String, base: HttpUrl): HttpUrl {
        val url = LegadoUrl.resolve(responseUrl, raw) ?: error("Invalid image URL")
        require(url.isHttps && url.username.isEmpty() && url.password.isEmpty() && url.fragment == null)
        require(LegadoRedirectPolicy.isSameOrigin(base, url) || isAllowedHost(url.host)) {
            "Unapproved 读漫屋 image host"
        }
        return url
    }

    private fun scalar(value: JsonElement?, max: Int): String {
        val primitive = value as? JsonPrimitive ?: error("Expected JSON scalar")
        require(primitive.isString || primitive.content.matches(Regex("-?(0|[1-9][0-9]*)")))
        return cleanText(primitive.content, max)
    }

    private fun cleanText(raw: String, max: Int): String {
        val value = raw.trim()
        require(value.isNotBlank() && value.length <= max && value.none { it.isISOControl() })
        return value
    }

    private fun cleanOptionalText(raw: String, max: Int): String? =
        raw.trim().takeIf { it.isNotBlank() }?.let { cleanText(it, max) }
}
