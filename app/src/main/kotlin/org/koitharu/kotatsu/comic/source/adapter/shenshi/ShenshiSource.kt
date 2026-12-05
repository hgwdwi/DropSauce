package org.koitharu.kotatsu.comic.source.adapter.shenshi

import okhttp3.HttpUrl
import org.jsoup.Jsoup
import org.koitharu.kotatsu.legado.LegadoUrl
import java.util.Locale

/** Native, JavaScript-free parser for the imported 绅士漫画 source's basic search/read path. */
internal object ShenshiSource {
    private const val MAX_HTML_CHARS = 1024 * 1024
    private const val MAX_SEARCH_RESULTS = 200
    private const val MAX_PAGES = 512
    private val imageExtension = Regex("""(?i)\.(?:webp|jpe?g|png)(?:\?[^"'<>\s]*)?$""")
    private val imageUrlPattern = Regex("""(?i)(?:https?:)?//[^"'<>\s]+?\.(?:webp|jpe?g|png)(?:\?[^"'<>\s]*)?""")

    private val authorTitle = Regex("""^\[([^\[\]]+)]-?\s*([^\[\]]+)""")
    private val categoryTitle = Regex("""^(.+?)\s+[–-]\s+(.+)$""")
    private val categoryNames = mapOf(
        "1" to "同人/汉化", "12" to "同人/日语", "16" to "同人/英语",
        "9" to "单行/汉化", "13" to "单行/日语", "17" to "单行/英语",
        "10" to "短篇/汉化", "14" to "短篇/日语", "18" to "短篇/英语",
        "2" to "CG", "3" to "Cos", "37" to "AI", "22" to "3D",
        "23" to "3D/汉化", "24" to "3D/其它", "20" to "韩漫/汉化", "21" to "韩漫/生肉",
    )

    val defaultBase: HttpUrl = parseBase("https://www.wn03.ru/")

    data class SearchRequest(val url: HttpUrl, val mode: String)
    data class SearchItem(
        val title: String,
        val url: String,
        val coverUrl: String?,
        val author: String?,
        val category: String?,
        val imageCount: Int?,
    )

    fun parseBase(raw: String): HttpUrl {
        require(raw.length in 1..2048 && raw.none { it.isISOControl() })
        val url = LegadoUrl.parse(raw.trim())
        require(url.isHttps && url.username.isEmpty() && url.password.isEmpty())
        require(url.encodedPath == "/" && url.encodedQuery == null && url.fragment == null)
        require(url.port == 443) { "Only standard HTTPS origins are supported" }
        val host = url.host.lowercase(Locale.ROOT)
        require(host.contains('.') && !host.startsWith('.') && !host.endsWith('.'))
        require(!host.matches(Regex("""\d{1,3}(?:\.\d{1,3}){3}""")) && !host.startsWith("["))
        require(!listOf("localhost", ".localhost", ".local", ".internal", ".test", ".invalid", ".example")
            .any { host == it || host.endsWith(it) }) { "A public HTTPS domain is required" }
        return url
    }

    private const val COLLECTION_MARKER = "dropsauce_collection"

    /** Internal same-origin URL used to identify the imported source's @collection view. */
    fun collectionUrl(base: HttpUrl, query: String): HttpUrl {
        require(query.isNotBlank() && query.length <= 256 && query.none { it.isISOControl() })
        return keywordSearchRequest(base, query, 1).url.newBuilder()
            .addQueryParameter(COLLECTION_MARKER, "1")
            .build()
    }

    fun collectionQuery(workUrl: HttpUrl, base: HttpUrl): String? {
        requireSiteOrigin(workUrl, base)
        if (workUrl.encodedPath != "/q/" || workUrl.queryParameter(COLLECTION_MARKER) != "1") return null
        return workUrl.queryParameter("q")?.trim()?.takeIf {
            it.isNotEmpty() && it.length <= 256 && it.none(Char::isISOControl)
        }
    }

    /** Force the imported source's /q/ keyword route, including terms beginning with # or ■. */
    fun keywordSearchRequest(base: HttpUrl, rawQuery: String, page: Int = 1): SearchRequest {
        require(page in 1..1000)
        require(rawQuery.length in 1..256 && rawQuery.none { it.isISOControl() })
        val term = rawQuery.trim()
        require(term.isNotEmpty())
        val url = base.newBuilder()
            .addPathSegment("q")
            .addPathSegment("")
            .addQueryParameter("q", term)
            .addQueryParameter("m", "")
            .addQueryParameter("f", "_all")
            .addQueryParameter("s", "create_time_DESC")
            .addQueryParameter("p", page.toString())
            .build()
        return SearchRequest(url, "keyword")
    }

    /** Search syntax: plain text, #tag, ■category-code; @collection is handled by the adapter. */
    fun searchRequest(base: HttpUrl, rawQuery: String, page: Int = 1): SearchRequest {
        require(page in 1..1000)
        require(rawQuery.length in 1..256 && rawQuery.none { it.isISOControl() })
        val query = rawQuery.trim()
        require(query.isNotEmpty())
        return when {
            query.startsWith("#") || query.startsWith("＃") -> {
                val tag = query.drop(1).trim()
                require(tag.isNotEmpty() && tag.length <= 80 && !tag.contains('/'))
                SearchRequest(
                    base.newBuilder().addPathSegment("albums-index-page-$page-tag-$tag.html").build(),
                    "tag",
                )
            }
            query.startsWith("■") -> {
                val code = query.drop(1).trim()
                require(code in categoryNames) { "Unsupported category" }
                val categoryPath = if (page == 1) {
                    "albums-index-cate-$code.html"
                } else {
                    "albums-index-page-$page-cate-$code.html"
                }
                SearchRequest(
                    base.newBuilder().addPathSegment(categoryPath).build(),
                    "category",
                )
            }
            else -> keywordSearchRequest(base, query, page)
        }
    }

    fun searchItems(html: String, responseUrl: HttpUrl, base: HttpUrl, mode: String): List<SearchItem> {
        requireSiteOrigin(responseUrl, base)
        require(html.length in 1..MAX_HTML_CHARS)
        require(mode in setOf("keyword", "tag", "category"))
        val document = Jsoup.parse(html, responseUrl.toString())
        val rows = document.select("#classify_container li")
            .ifEmpty { document.select(".item-data .itemnar") }
        require(rows.size <= MAX_SEARCH_RESULTS)
        return rows.mapNotNull { row ->
            val image = row.selectFirst("img")
            val anchor = row.selectFirst("a[href]") ?: return@mapNotNull null
            val rawTitle = anchor.text().trim().ifBlank {
                image?.attr("alt").orEmpty().trim()
            }
            if (rawTitle.isBlank()) return@mapNotNull null
            val match = authorTitle.find(rawTitle)
            val fallback = if (mode == "category") categoryTitle.find(rawTitle) else null
            val title = (match?.groupValues?.get(2) ?: fallback?.groupValues?.get(2) ?: rawTitle).trim()
            val author = match?.groupValues?.get(1)?.trim()
                ?: fallback?.groupValues?.get(1)?.trim()
            require(title.isNotBlank() && title.length <= 300)
            val detail = LegadoUrl.resolve(responseUrl, anchor.attr("href"))
                ?: error("Invalid 绅士漫画 detail URL")
            requireSiteOrigin(detail, base)
            val coverRaw = image?.let {
                sequenceOf(it.attr("data-src"), it.attr("data-original"), it.attr("src"))
                    .firstOrNull { it.isNotBlank() }
            }
            val cover = coverRaw?.let { resolveImage(responseUrl, it, base).toString() }
            val info = row.selectFirst(".info")?.text().orEmpty()
            val imageCount = Regex("""(\d+)\s*张图""").find(info)?.groupValues?.get(1)?.toIntOrNull()
            val categoryId = row.classNames().firstOrNull { it.startsWith("cate-") }?.removePrefix("cate-")
            val category = categoryNames[categoryId]
            SearchItem(title, detail.toString(), cover, author, category, imageCount)
        }.distinctBy { it.url }
    }

    fun nextPage(html: String, responseUrl: HttpUrl, base: HttpUrl, currentPage: Int): Int? {
        requireSiteOrigin(responseUrl, base)
        require(html.length in 1..MAX_HTML_CHARS && currentPage in 1..1000)
        val document = Jsoup.parse(html, responseUrl.toString())
        val candidates = document.select(".block-pagination a[href], a[rel=next]")
            .mapNotNull { anchor ->
                val target = LegadoUrl.resolve(responseUrl, anchor.attr("href")) ?: return@mapNotNull null
                requireSiteOrigin(target, base)
                val pathPage = Regex("""(?:^|-)page-(\d+)(?:-|\.|$)""")
                    .find(target.encodedPath)?.groupValues?.get(1)?.toIntOrNull()
                val queryPage = target.queryParameter("p")?.toIntOrNull()
                val textPage = anchor.text().trim().toIntOrNull()
                listOfNotNull(pathPage, queryPage, textPage).firstOrNull { it > currentPage }
            }
        return candidates.minOrNull()?.takeIf { it <= 1000 }
    }

    /** The imported source exposes each ordinary album as a single chapter. */
    fun singleChapterTitle(): String = "单章"

    fun pageUrls(html: String, chapterUrl: HttpUrl, base: HttpUrl): List<String> {
        requireSiteOrigin(chapterUrl, base)
        require(html.length in 1..MAX_HTML_CHARS)
        val candidates = LinkedHashSet<String>()
        val document = Jsoup.parse(html, chapterUrl.toString())
        document.select("img[src], img[data-src], img[data-original], img[data-lazy-src]").forEach { image ->
            sequenceOf(image.attr("data-src"), image.attr("data-original"), image.attr("data-lazy-src"), image.attr("src"))
                .firstOrNull { it.isNotBlank() && !it.startsWith("data:", ignoreCase = true) }
                ?.let(candidates::add)
        }
        imageUrlPattern.findAll(html).forEach { candidates += it.value }
        val urls = candidates.mapNotNull { raw ->
            if (!imageExtension.containsMatchIn(raw)) return@mapNotNull null
            resolveImage(chapterUrl, raw, base).toString()
        }.distinct()
        require(urls.isNotEmpty()) { "No image URLs found in album page" }
        require(urls.size <= MAX_PAGES) { "Album page exceeds the image reference limit" }
        return urls
    }

    fun requireSiteOrigin(url: HttpUrl, base: HttpUrl) {
        require(url.isHttps && url.username.isEmpty() && url.password.isEmpty() && url.fragment == null)
        require(url.port == 443 && url.host == base.host)
    }

    fun isAllowedImageUrl(url: HttpUrl, base: HttpUrl): Boolean {
        if (!url.isHttps || url.username.isNotEmpty() || url.password.isNotEmpty() ||
            url.fragment != null || url.port != 443) return false
        val host = url.host.lowercase(Locale.ROOT)
        if (host == base.host) return true
        if (!host.contains('.') || host.matches(Regex("""\d{1,3}(?:\.\d{1,3}){3}"""))) return false
        return !listOf("localhost", ".localhost", ".local", ".internal", ".test", ".invalid", ".example")
            .any { host == it || host.endsWith(it) }
    }

    private fun resolveImage(responseUrl: HttpUrl, raw: String, base: HttpUrl): HttpUrl {
        val url = LegadoUrl.resolve(responseUrl, raw) ?: error("Invalid image URL")
        require(isAllowedImageUrl(url, base)) { "Unapproved 绅士漫画 image host" }
        return url
    }
}
