package io.github.hgwdwi.tsubakireader.next.source

import io.github.hgwdwi.tsubakireader.next.data.SourceRecordEntity
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.CookieJar
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup

/**
 * JavaScript-free native port of the former Shenshi adapter.
 *
 * The source is seeded disabled. Search, collection pagination, chapter and image requests use
 * the same MangaSourceEngine contract and five-stage image acceptance as the other native sources.
 */
class ShenshiNativeMangaSourceEngine(
    private val transport: ShenshiTransport = OkHttpShenshiTransport()
) : MangaSourceEngine {

    override val engineId: String = ENGINE_ID
    private val knownPages = LinkedHashSet<String>()

    override suspend fun test(source: SourceDescriptor): SourceTestReport {
        val now = System.currentTimeMillis()
        return try {
            val base = config(source)
            val html = transport.htmlGet(base, base)
            require(html.isNotBlank()) { "绅士漫画首页返回空内容" }
            SourceTestReport(
                sourceId = source.id,
                family = SourceFamily.MANGA,
                verification = SourceVerification.CONNECTIVITY_PASSED,
                stage = "BASE_URL",
                checkedAtEpochMs = now,
                safeMessage = "绅士漫画站点可连接；搜索、章节和图片仍需完整验收"
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            SourceTestReport(
                sourceId = source.id,
                family = SourceFamily.MANGA,
                verification = SourceVerification.FAILED,
                stage = "BASE_URL",
                checkedAtEpochMs = now,
                safeMessage = error.message?.take(180) ?: "绅士漫画连接失败"
            )
        }
    }

    override suspend fun search(
        source: SourceDescriptor,
        request: MangaSearchRequest
    ): List<MangaSearchHit> = searchPage(source, request).hits

    override suspend fun searchPage(
        source: SourceDescriptor,
        request: MangaSearchRequest
    ): MangaSearchPage {
        require(request.keyword.isNotBlank() && request.keyword.length <= MAX_QUERY_LENGTH &&
            request.keyword.none { it.isISOControl() }) { "绅士漫画搜索关键词无效" }
        require(request.page in 1..MAX_SEARCH_PAGES) { "绅士漫画搜索页码超出限制" }

        val base = config(source)
        val query = request.keyword.trim()
        val categoryIndex = request.filters.firstOrNull { it.index == 0 }
            ?.value?.toIntOrNull() ?: 0
        require(categoryIndex >= 0) { "绅士漫画分类选项无效" }
        val categoryCode = if (categoryIndex == 0) null
            else ShenshiNativeSource.categoryCodeForOptionIndex(categoryIndex)
                ?: throw IllegalArgumentException("绅士漫画分类选项已变化，请重新加载筛选条件")
        val rawTag = request.filters.firstOrNull { it.index == 1 }?.value?.trim().orEmpty()
        val tag = rawTag.removePrefix("#").removePrefix("＃").trim()
        require(tag.length <= 80 && !tag.contains('/')) { "绅士漫画标签筛选无效" }
        require(categoryCode == null || tag.isBlank()) {
            "绅士漫画分类和标签筛选不能同时使用"
        }

        val explicitRoute = query.startsWith("@") || query.startsWith("#") ||
            query.startsWith("＃") || query.startsWith("■")
        val effectiveQuery = when {
            explicitRoute -> query
            categoryCode != null -> "■" + categoryCode
            tag.isNotBlank() -> "#" + tag
            else -> query
        }
        val localKeyword = if (!explicitRoute && (categoryCode != null || tag.isNotBlank())) {
            query
        } else {
            null
        }
        val collectionQuery = effectiveQuery.takeIf { it.startsWith("@") }?.drop(1)?.trim()
        require(collectionQuery == null || collectionQuery.isNotEmpty()) { "合集名称不能为空" }
        require(collectionQuery == null || request.page == 1) { "合集搜索只需从第一页开始" }

        val searchRequest = if (collectionQuery != null) {
            ShenshiNativeSource.keywordSearchRequest(base, collectionQuery, 1)
        } else {
            ShenshiNativeSource.searchRequest(base, effectiveQuery, request.page)
        }
        val html = transport.htmlGet(searchRequest.url, base)
        val parsedItems = ShenshiNativeSource.searchItems(
            html, searchRequest.url, base, searchRequest.mode
        )
        val items = if (localKeyword.isNullOrBlank()) parsedItems else parsedItems.filter { item ->
            item.title.contains(localKeyword, ignoreCase = true) ||
                item.author?.contains(localKeyword, ignoreCase = true) == true
        }

        // Match the imported source behaviour: @query becomes one synthetic work only when
        // the first result page contains multiple albums.
        if (collectionQuery != null && items.size > 1) {
            val collectionUrl = ShenshiNativeSource.collectionUrl(base, collectionQuery)
            return MangaSearchPage(
                page = 1,
                hits = listOf(
                    MangaSearchHit(
                        sourceId = source.id,
                        title = "📚" + collectionQuery,
                        author = null,
                        detailUrl = collectionUrl.toString(),
                        coverUrl = null,
                        latestChapter = items.size.toString() + " 部作品"
                    )
                ),
                hasNextPage = false
            )
        }

        val hits = items.map { item ->
            MangaSearchHit(
                sourceId = source.id,
                title = item.title,
                author = item.author,
                detailUrl = item.url,
                coverUrl = item.coverUrl,
                latestChapter = item.imageCount?.let { it.toString() + " 张图" }
            )
        }
        val nextPage = if (collectionQuery == null) {
            ShenshiNativeSource.nextPage(
                html, searchRequest.url, base, request.page
            )
        } else {
            null
        }
        return MangaSearchPage(
            page = request.page,
            hits = hits,
            hasNextPage = nextPage != null
        )
    }

    override suspend fun loadFilters(
        source: SourceDescriptor
    ): List<MangaSourceFilterDescriptor> {
        config(source)
        return listOf(
            MangaSourceFilterDescriptor(
                index = 0,
                name = "分类",
                kind = MangaSourceFilterKind.SELECT,
                options = listOf("全部") + ShenshiNativeSource.categoryOptions,
                initialValue = "0"
            ),
            MangaSourceFilterDescriptor(
                index = 1,
                name = "标签",
                kind = MangaSourceFilterKind.TEXT,
                initialValue = ""
            )
        )
    }

    override suspend fun loadDetail(
        source: SourceDescriptor,
        detailUrl: String
    ): MangaDetail {
        val base = config(source)
        val url = ShenshiNativeSource.parseSiteUrl(detailUrl, base)
        val collectionQuery = ShenshiNativeSource.collectionQuery(url, base)
        if (collectionQuery != null) {
            return MangaDetail(
                sourceId = source.id,
                title = "📚" + collectionQuery,
                description = "由绅士漫画搜索结果组成的合集；目录会自动读取可用分页。",
                coverUrl = null,
                chapterIndexUrl = url.toString()
            )
        }

        val html = transport.htmlGet(url, base)
        val info = ShenshiNativeSource.workInfo(html, url, base)
        return MangaDetail(
            sourceId = source.id,
            title = info.title,
            description = info.description,
            coverUrl = info.coverUrl,
            chapterIndexUrl = url.toString(),
            author = info.author,
            genres = info.categories
        )
    }

    override suspend fun loadChapters(
        source: SourceDescriptor,
        detail: MangaDetail
    ): List<MangaChapter> {
        require(detail.sourceId == source.id) { "漫画详情不属于当前绅士漫画来源" }
        val base = config(source)
        val detailUrl = ShenshiNativeSource.parseSiteUrl(detail.chapterIndexUrl, base)
        val collectionQuery = ShenshiNativeSource.collectionQuery(detailUrl, base)
        if (collectionQuery != null) {
            return loadCollectionChapters(source.id, detailUrl, collectionQuery, base)
        }
        return listOf(
            MangaChapter(
                title = ShenshiNativeSource.singleChapterTitle(),
                url = detailUrl.toString(),
                order = 0
            )
        )
    }

    private suspend fun loadCollectionChapters(
        sourceId: String,
        collectionUrl: HttpUrl,
        query: String,
        base: HttpUrl
    ): List<MangaChapter> {
        val chapters = ArrayList<MangaChapter>()
        val seenUrls = LinkedHashSet<String>()
        var page = 1
        var pagesLoaded = 0
        while (true) {
            require(pagesLoaded < MAX_COLLECTION_PAGES) {
                "绅士漫画合集超过分页安全上限"
            }
            val request = ShenshiNativeSource.keywordSearchRequest(base, query, page)
            val html = transport.htmlGet(request.url, base)
            val items = ShenshiNativeSource.searchItems(html, request.url, base, request.mode)
            items.forEach { item ->
                if (seenUrls.add(item.url)) {
                    require(chapters.size < MAX_COLLECTION_CHAPTERS) {
                        "绅士漫画合集超过章节安全上限"
                    }
                    chapters += MangaChapter(
                        title = item.title,
                        url = item.url,
                        order = chapters.size
                    )
                }
            }
            pagesLoaded++
            val nextPage = ShenshiNativeSource.nextPage(html, request.url, base, page) ?: break
            require(nextPage > page) { "绅士漫画合集分页无效" }
            page = nextPage
        }
        require(chapters.isNotEmpty()) { "绅士漫画合集没有作品" }
        require(ShenshiNativeSource.collectionQuery(collectionUrl, base) == query)
        return chapters
    }

    override suspend fun loadPages(
        source: SourceDescriptor,
        chapter: MangaChapter
    ): List<MangaPageRef> {
        val base = config(source)
        val chapterUrl = ShenshiNativeSource.parseSiteUrl(chapter.url, base)
        val galleryUrl = ShenshiNativeSource.galleryUrl(chapterUrl, base)
        val html = transport.htmlGet(galleryUrl, base)
        val urls = ShenshiNativeSource.pageUrls(html, galleryUrl, base)
        val pages = urls.mapIndexed { index, url ->
            MangaPageRef(
                pageNumber = index,
                imageUrl = url,
                // The gallery page is the actual browser document that exposed these CDN URLs.
                referer = galleryUrl.toString()
            )
        }
        synchronized(knownPages) {
            pages.forEach { page ->
                knownPages += pageKey(page)
            }
            while (knownPages.size > MAX_PAGE_REFERENCES) {
                val iterator = knownPages.iterator()
                iterator.next()
                iterator.remove()
            }
        }
        return pages
    }

    override suspend fun fetchImage(
        source: SourceDescriptor,
        page: MangaPageRef
    ): ByteArray {
        val base = config(source)
        require(synchronized(knownPages) { pageKey(page) in knownPages }) {
            "图片引用不属于当前绅士漫画阅读会话"
        }
        val imageUrl = ShenshiNativeSource.parseImageUrl(page.imageUrl, base)
        val referer = ShenshiNativeSource.parseSiteUrl(
            page.referer ?: error("绅士漫画图片缺少 Referer"), base
        )
        val bytes = try {
            transport.image(imageUrl, referer)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (galleryRefererError: Exception) {
            // Community WNACG clients first send the chapter/gallery URL, then retry once
            // with the site origin. Some CDN edges accept only one of these two Referers.
            if (referer == base) throw galleryRefererError
            try {
                transport.image(imageUrl, base)
            } catch (originRefererError: Exception) {
                originRefererError.addSuppressed(galleryRefererError)
                throw originRefererError
            }
        }
        require(bytes.isNotEmpty()) { "绅士漫画图片响应为空" }
        return bytes
    }

    private fun config(source: SourceDescriptor): HttpUrl {
        require(supports(source)) { "该来源不是绅士漫画原生适配配置" }
        val root = Json.parseToJsonElement(source.rawConfiguration).jsonObject
        val raw = root["baseUrl"]?.jsonPrimitive?.contentOrNull
            ?.takeIf(String::isNotBlank) ?: source.baseUrl
        val configured = ShenshiNativeSource.parseBase(raw)
        val descriptor = ShenshiNativeSource.parseBase(source.baseUrl)
        require(configured == descriptor) { "绅士漫画来源地址与原生配置不一致" }
        return configured
    }

    private fun pageKey(page: MangaPageRef): String =
        page.imageUrl + "\n" + page.referer.orEmpty() + "\n" + page.pageNumber

    companion object {
        const val ENGINE_ID = "shenshi-native-v1"
        private const val MAX_QUERY_LENGTH = 256
        private const val MAX_SEARCH_PAGES = 1000
        private const val MAX_COLLECTION_PAGES = 50
        private const val MAX_COLLECTION_CHAPTERS = 1000
        private const val MAX_PAGE_REFERENCES = 2048

        fun supports(source: SourceDescriptor): Boolean = runCatching {
            Json.parseToJsonElement(source.rawConfiguration).jsonObject["engine"]
                ?.jsonPrimitive?.contentOrNull == ENGINE_ID
        }.getOrDefault(false)
    }
}

internal object ShenshiNativeSource {
    private const val MAX_HTML_CHARS = 1024 * 1024
    private const val MAX_SEARCH_RESULTS = 200
    private const val MAX_PAGES = 512
    private const val COLLECTION_MARKER = "dropsauce_collection"
    private const val ORIGINAL_HOST = "www.wnacg.buzz"
    private const val ALTERNATE_HOST = "xn--zqss13cbje92k.luoyacheng.ip-ddns.com"
    private const val LEGACY_HOST = "www.wn03.ru"
    private val knownSiteHosts = setOf(
        ORIGINAL_HOST,
        "www.wnacg.site",
        "www.wnacg.com",
        "www.wnacg.ru",
        "www.wn01.cfd",
        "www.wnmanga.shop",
        "www.cloudwn.shop",
        ALTERNATE_HOST,
        LEGACY_HOST
    )

    private val imageExtension =
        Regex("""(?i)\.(?:webp|jpe?g|png)(?:\?[^"'<>\s]*)?$""")
    private val imageUrlPattern =
        Regex("""(?i)(?:https?:)?//[^"'<>\s]+?\.(?:webp|jpe?g|png)(?:\?[^"'<>\s]*)?""")
    private val authorTitle = Regex("""^\[([^\[\]]+)]-?\s*([^\[\]]+)""")
    private val categoryTitle = Regex("""^(.+?)\s+[–-]\s+(.+)$""")
    private val categoryNames = linkedMapOf(
        "1" to "同人/汉化", "12" to "同人/日语", "16" to "同人/英语",
        "9" to "单行/汉化", "13" to "单行/日语", "17" to "单行/英语",
        "10" to "短篇/汉化", "14" to "短篇/日语", "18" to "短篇/英语",
        "2" to "CG", "3" to "Cos", "37" to "AI", "22" to "3D",
        "23" to "3D/汉化", "24" to "3D/其它", "20" to "韩漫/汉化", "21" to "韩漫/生肉"
    )
    val categoryOptions: List<String> = categoryNames.values.toList()

    fun categoryCodeForOptionIndex(index: Int): String? =
        if (index <= 0) null else categoryNames.keys.elementAtOrNull(index - 1)

    val defaultBase: HttpUrl = parseBase("https://" + ORIGINAL_HOST + "/")

    data class SearchRequest(val url: HttpUrl, val mode: String)
    data class SearchItem(
        val title: String,
        val url: String,
        val coverUrl: String?,
        val author: String?,
        val category: String?,
        val imageCount: Int?
    )
    data class WorkInfo(
        val title: String,
        val author: String?,
        val coverUrl: String?,
        val description: String?,
        val categories: List<String>
    )

    fun parseBase(raw: String): HttpUrl {
        require(raw.length in 1..2048 && raw.none { it.isISOControl() })
        val url = raw.trim().toHttpUrl()
        require(url.isHttps && url.port == 443 && url.username.isEmpty() && url.password.isEmpty())
        require(url.encodedPath == "/" && url.encodedQuery == null && url.fragment == null)
        require(isAllowedSiteHost(url.host)) { "绅士漫画仅允许已核验的 HTTPS 站点域名" }
        return url
    }

    fun isAllowedSiteHost(host: String): Boolean =
        host.lowercase(Locale.ROOT) in knownSiteHosts

    fun collectionUrl(base: HttpUrl, query: String): HttpUrl {
        require(query.isNotBlank() && query.length <= 256 && query.none { it.isISOControl() })
        return keywordSearchRequest(base, query, 1).url.newBuilder()
            .addQueryParameter(COLLECTION_MARKER, "1")
            .build()
    }

    fun collectionQuery(workUrl: HttpUrl, base: HttpUrl): String? {
        requireSiteOrigin(workUrl, base)
        if (workUrl.encodedPath != "/q/" ||
            workUrl.queryParameter(COLLECTION_MARKER) != "1") return null
        return workUrl.queryParameter("q")?.trim()?.takeIf {
            it.isNotEmpty() && it.length <= 256 && it.none(Char::isISOControl)
        }
    }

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
                    base.newBuilder()
                        .addPathSegment("albums-index-page-" + page + "-tag-" + tag + ".html")
                        .build(),
                    "tag"
                )
            }
            query.startsWith("■") -> {
                val code = query.drop(1).trim()
                require(code in categoryNames) { "不支持的绅士漫画分类" }
                val path = "albums-index-page-" + page + "-cate-" + code + ".html"
                SearchRequest(base.newBuilder().addPathSegment(path).build(), "category")
            }
            else -> keywordSearchRequest(base, query, page)
        }
    }

    fun searchItems(
        html: String,
        responseUrl: HttpUrl,
        base: HttpUrl,
        mode: String
    ): List<SearchItem> {
        requireSiteOrigin(responseUrl, base)
        require(html.length in 1..MAX_HTML_CHARS)
        require(mode in setOf("keyword", "tag", "category"))
        val document = Jsoup.parse(html, responseUrl.toString())
        val rows = document.select("#classify_container li")
            .ifEmpty { document.select(".gallary_item") }
            .ifEmpty { document.select(".item-data .itemnar") }
        require(rows.size <= MAX_SEARCH_RESULTS)
        return rows.mapNotNull { row ->
            val image = row.selectFirst("img")
            val anchor = row.selectFirst(".title > a[href]") ?: row.selectFirst("a[href]")
                ?: return@mapNotNull null
            val rawTitle = anchor.text().trim().ifBlank {
                image?.attr("alt").orEmpty().trim()
            }.ifBlank { anchor.attr("title").trim() }
            if (rawTitle.isBlank()) return@mapNotNull null
            val authorMatch = authorTitle.find(rawTitle)
            val categoryMatch = if (mode == "category") categoryTitle.find(rawTitle) else null
            val title = (authorMatch?.groupValues?.get(2)
                ?: categoryMatch?.groupValues?.get(2)
                ?: rawTitle).trim()
            val author = authorMatch?.groupValues?.get(1)?.trim()
                ?: categoryMatch?.groupValues?.get(1)?.trim()
            require(title.isNotBlank() && title.length <= 300)
            val detail = responseUrl.resolve(anchor.attr("href"))
                ?: error("绅士漫画详情链接无效")
            requireSiteOrigin(detail, base)
            val coverRaw = image?.let {
                sequenceOf(
                    it.attr("data-src"), it.attr("data-original"),
                    it.attr("data-lazy-src"), it.attr("src")
                ).firstOrNull(String::isNotBlank)
            }
            val cover = coverRaw?.let { resolveImage(responseUrl, it, base).toString() }
            val info = row.selectFirst(".info")?.text().orEmpty()
            val imageCount = Regex("""(\d+)\s*张图""")
                .find(info)?.groupValues?.get(1)?.toIntOrNull()
            val categoryId = row.classNames()
                .firstOrNull { it.startsWith("cate-") }?.removePrefix("cate-")
            SearchItem(title, detail.toString(), cover, author, categoryNames[categoryId], imageCount)
        }.distinctBy { it.url }
    }

    fun workInfo(html: String, detailUrl: HttpUrl, base: HttpUrl): WorkInfo {
        requireSiteOrigin(detailUrl, base)
        require(html.length in 1..MAX_HTML_CHARS)
        val document = Jsoup.parse(html, detailUrl.toString())
        val title = sequenceOf(
            document.selectFirst("meta[property=og:title]")?.attr("content"),
            document.selectFirst("div.comicInfo .detinfo h1")?.text(),
            document.selectFirst("h1")?.text(),
            document.selectFirst("h2")?.text(),
            document.selectFirst(".album-title")?.text(),
            document.title()
        ).filterNotNull().map(String::trim).firstOrNull(String::isNotBlank)
            ?: error("绅士漫画详情页缺少作品标题")
        require(title.length <= 300 && title.none { it.isISOControl() })

        val authorNode = document.select("span").firstOrNull {
            it.ownText().trim().matches(Regex("^作\\s*者.*"))
        }
        val author = authorNode?.text()
            ?.replace(Regex("^作\\s*者[\\s：:]*"), "")
            ?.let { cleanOptionalText(it, 200) }
        val coverRaw = sequenceOf(
            document.selectFirst("meta[property=og:image]")?.attr("content"),
            document.selectFirst("div.uwthumb img")?.let { imageRaw(it) },
            document.selectFirst("div.comicInfo img")?.let { imageRaw(it) },
            document.selectFirst(".album-cover img")?.let { imageRaw(it) },
            document.selectFirst(".cover img")?.let { imageRaw(it) },
            document.selectFirst("#cover img")?.let { imageRaw(it) }
        ).filterNotNull().firstOrNull(String::isNotBlank)
        val cover = coverRaw?.let { resolveImage(detailUrl, it, base).toString() }
        val description = sequenceOf(
            document.selectFirst(".description")?.text(),
            document.selectFirst(".summary")?.text(),
            document.selectFirst(".detinfo .content")?.text()
        ).filterNotNull().firstOrNull(String::isNotBlank)?.let {
            cleanOptionalText(it, 12_000)
        }
        val categories = document.select(".tags a, .tag a, .category a")
            .map { it.text().trim() }
            .filter { it.isNotBlank() && it.length <= 80 }
            .distinct()
            .take(50)
        return WorkInfo(title, author, cover, description, categories)
    }

    fun nextPage(
        html: String,
        responseUrl: HttpUrl,
        base: HttpUrl,
        currentPage: Int
    ): Int? {
        requireSiteOrigin(responseUrl, base)
        require(html.length in 1..MAX_HTML_CHARS && currentPage in 1..1000)
        val candidates = Jsoup.parse(html, responseUrl.toString())
            .select(".block-pagination a[href], a[rel=next]")
            .mapNotNull { anchor ->
                val target = responseUrl.resolve(anchor.attr("href"))
                    ?: return@mapNotNull null
                requireSiteOrigin(target, base)
                val pathPage = Regex("""(?:^|-)page-(\d+)(?:-|\.|$)""")
                    .find(target.encodedPath)?.groupValues?.get(1)?.toIntOrNull()
                val queryPage = target.queryParameter("p")?.toIntOrNull()
                val textPage = anchor.text().trim().toIntOrNull()
                listOfNotNull(pathPage, queryPage, textPage)
                    .firstOrNull { it > currentPage }
            }
        return candidates.minOrNull()?.takeIf { it <= 1000 }
    }

    fun singleChapterTitle(): String = "单章"

    fun galleryUrl(chapterUrl: HttpUrl, base: HttpUrl): HttpUrl {
        requireSiteOrigin(chapterUrl, base)
        val galleryPath = chapterUrl.encodedPath.replace("-index-", "-gallery-")
        val gallery = chapterUrl.newBuilder().encodedPath(galleryPath).build()
        requireSiteOrigin(gallery, base)
        return gallery
    }

    fun pageUrls(html: String, chapterUrl: HttpUrl, base: HttpUrl): List<String> {
        requireSiteOrigin(chapterUrl, base)
        require(html.length in 1..MAX_HTML_CHARS)
        val decoded = MMLookReaderImageDecoder.decode(
            html, MAX_HTML_CHARS, MAX_PAGES
        ) { raw -> resolveImage(chapterUrl, raw, base).toString() }
        if (decoded != null) return decoded
        val candidates = LinkedHashSet<String>()
        val document = Jsoup.parse(html, chapterUrl.toString())
        document.select("img[src], img[data-src], img[data-original], img[data-lazy-src]")
            .forEach { image ->
                sequenceOf(
                    image.attr("data-src"), image.attr("data-original"),
                    image.attr("data-lazy-src"), image.attr("src")
                ).firstOrNull {
                    it.isNotBlank() && !it.startsWith("data:", ignoreCase = true)
                }?.let(candidates::add)
            }
        imageUrlPattern.findAll(html).forEach { candidates += it.value }
        val urls = candidates.mapNotNull { raw ->
            if (!imageExtension.containsMatchIn(raw)) return@mapNotNull null
            resolveImage(chapterUrl, raw, base).toString()
        }.distinct()
        require(urls.isNotEmpty()) { "绅士漫画章节没有找到图片" }
        require(urls.size <= MAX_PAGES) { "绅士漫画章节图片数量超过安全上限" }
        return urls
    }

    private fun canonicalizeKnownSiteMirror(url: HttpUrl, base: HttpUrl): HttpUrl =
        if (isAllowedSiteHost(url.host)) url.newBuilder().host(base.host).build() else url

    fun parseSiteUrl(raw: String, base: HttpUrl): HttpUrl {
        require(raw.length in 1..8192 && raw.none { it.isISOControl() })
        val url = base.resolve(raw.trim())?.let { canonicalizeKnownSiteMirror(it, base) }
            ?: error("绅士漫画页面地址无效")
        requireSiteOrigin(url, base)
        return url
    }

    fun parseImageUrl(raw: String, base: HttpUrl): HttpUrl {
        require(raw.length in 1..8192 && raw.none { it.isISOControl() })
        val url = base.resolve(raw.trim()) ?: error("绅士漫画图片地址无效")
        require(isAllowedImageUrl(url, base)) { "绅士漫画图片域名不安全" }
        return url
    }

    fun requireSiteOrigin(url: HttpUrl, base: HttpUrl) {
        require(url.isHttps && url.port == 443 && url.username.isEmpty() &&
            url.password.isEmpty() && url.fragment == null && url.host == base.host) {
            "绅士漫画页面禁止跨站跳转"
        }
    }

    fun isAllowedImageUrl(url: HttpUrl, base: HttpUrl): Boolean {
        if (!url.isHttps || url.port != 443 || url.username.isNotEmpty() ||
            url.password.isNotEmpty() || url.fragment != null) return false
        val host = url.host.lowercase(Locale.ROOT)
        if (host == base.host) return true
        if (!host.contains('.') || host.matches(Regex("""\d{1,3}(?:\.\d{1,3}){3}"""))) return false
        return !listOf(
            "localhost", ".localhost", ".local", ".internal", ".test", ".invalid",
            ".example"
        ).any { host == it || host.endsWith(it) }
    }

    private fun resolveImage(responseUrl: HttpUrl, raw: String, base: HttpUrl): HttpUrl {
        val url = responseUrl.resolve(raw) ?: error("绅士漫画图片地址无效")
        require(isAllowedImageUrl(url, base)) { "绅士漫画图片域名不在允许范围内" }
        return url
    }

    private fun imageRaw(image: org.jsoup.nodes.Element): String =
        sequenceOf(
            image.attr("data-src"), image.attr("data-original"),
            image.attr("data-lazy-src"), image.attr("src")
        ).firstOrNull(String::isNotBlank).orEmpty()

    private fun cleanOptionalText(raw: String, max: Int): String? =
        raw.trim().takeIf(String::isNotBlank)?.let {
            require(it.length <= max && it.none(Char::isISOControl))
            it
        }
}

interface ShenshiTransport {
    suspend fun htmlGet(url: HttpUrl, referer: HttpUrl): String
    suspend fun image(url: HttpUrl, referer: HttpUrl): ByteArray
}

/** HTTPS-only, cookie-free, redirect-closed and response-size-bounded transport. */
class OkHttpShenshiTransport(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(CookieJar.NO_COOKIES)
        .dns(ShenshiPublicDns)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(35, TimeUnit.SECONDS)
        .build()
) : ShenshiTransport {

    override suspend fun htmlGet(url: HttpUrl, referer: HttpUrl): String =
        fetch(url, referer, MAX_HTML_BYTES, ResponseKind.HTML).decodeToString().also {
            require(it.isNotBlank() && it.length <= MAX_HTML_BYTES) {
                "绅士漫画 HTML 响应为空或超出限制"
            }
        }

    override suspend fun image(url: HttpUrl, referer: HttpUrl): ByteArray =
        fetch(url, referer, MAX_IMAGE_BYTES, ResponseKind.IMAGE)

    private suspend fun fetch(
        url: HttpUrl,
        referer: HttpUrl,
        maxBytes: Int,
        responseKind: ResponseKind
    ): ByteArray = withContext(Dispatchers.IO) {
        require(url.isHttps && url.port == 443 && url.username.isEmpty() &&
            url.password.isEmpty() && url.fragment == null) { "绅士漫画请求 URL 不安全" }
        require(referer.isHttps && referer.port == 443 && referer.username.isEmpty() &&
            referer.password.isEmpty() && referer.fragment == null) { "绅士漫画 Referer 无效" }

        val accept = if (responseKind == ResponseKind.HTML) {
            "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
        } else {
            "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8"
        }
        val request = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", USER_AGENT)
            .header("Accept", accept)
            .header("Accept-Language", "zh-CN,zh;q=0.9,en-US;q=0.8,en;q=0.7")
            .header("Cache-Control", "no-cache")
            .header("Origin", referer.scheme + "://" + referer.host)
            .header("Referer", referer.toString())
            .build()

        ShenshiRequestPacing.awaitTurn()
        client.newCall(request).execute().use { response ->
            if (response.code != 200) {
                val server = response.header("server")?.take(40) ?: "unknown"
                val challenge = response.header("cf-mitigated")?.take(24) ?: "none"
                throw IllegalStateException(
                    "绅士漫画 HTTP " + response.code +
                        " host=" + url.host +
                        " referer=" + referer.host +
                        " server=" + server +
                        " challenge=" + challenge
                )
            }
            require(response.request.url == url && response.header("Content-Range") == null)
            val body = requireNotNull(response.body) { "绅士漫画响应内容为空" }
            val media = body.contentType()
            val mime = media?.let { it.type + "/" + it.subtype }?.lowercase().orEmpty()
            val accepted = when (responseKind) {
                ResponseKind.HTML -> mime == "text/html" || mime == "application/xhtml+xml"
                ResponseKind.IMAGE -> mime.startsWith("image/") || mime == "application/octet-stream"
            }
            require(accepted) { "绅士漫画响应类型不符合预期" }
            val declared = body.contentLength()
            require(declared != 0L && (declared < 0L || declared <= maxBytes.toLong())) {
                "绅士漫画响应超过大小限制"
            }
            val output = ByteArrayOutputStream(
                if (declared > 0L) minOf(declared.toInt(), 8192) else 8192
            )
            body.byteStream().use { input ->
                val buffer = ByteArray(8192)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    require(output.size() <= maxBytes - count) {
                        "绅士漫画响应超过大小限制"
                    }
                    output.write(buffer, 0, count)
                }
            }
            if (declared >= 0L) {
                require(output.size().toLong() == declared) { "绅士漫画响应长度不完整" }
            }
            require(output.size() > 0) { "绅士漫画响应为空" }
            output.toByteArray()
        }
    }

    private enum class ResponseKind { HTML, IMAGE }

    private companion object {
        const val MAX_HTML_BYTES = 1024 * 1024
        const val MAX_IMAGE_BYTES = 20 * 1024 * 1024
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/156.0.0.0 Safari/537.36"
    }
}

private object ShenshiRequestPacing {
    // The maintained WNACG source limits traffic to 50 requests/minute to avoid Cloudflare 429s.
    private const val MIN_INTERVAL_MS = 1_200L
    private val mutex = Mutex()
    private var lastRequestNanos = 0L

    suspend fun awaitTurn() = mutex.withLock {
        val elapsedMs = (System.nanoTime() - lastRequestNanos) / 1_000_000L
        val waitMs = MIN_INTERVAL_MS - elapsedMs
        if (lastRequestNanos != 0L && waitMs > 0L) delay(waitMs)
        lastRequestNanos = System.nanoTime()
    }
}

private object ShenshiPublicDns : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val addresses = Dns.SYSTEM.lookup(hostname)
        if (addresses.isEmpty() || addresses.any { !isPublic(it) }) {
            throw UnknownHostException("绅士漫画域名解析到非公网地址")
        }
        return addresses
    }

    private fun isPublic(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress || address.isLoopbackAddress ||
            address.isLinkLocalAddress || address.isSiteLocalAddress ||
            address.isMulticastAddress) return false
        val bytes = address.address
        if (bytes.size == 4) {
            val a = bytes[0].toInt() and 0xff
            val b = bytes[1].toInt() and 0xff
            val c = bytes[2].toInt() and 0xff
            if (a == 0 || a == 10 || a == 127 || a >= 224) return false
            if (a == 100 && b in 64..127) return false
            if (a == 169 && b == 254) return false
            if (a == 172 && b in 16..31) return false
            if (a == 192 && (b == 0 || b == 168)) return false
            if (a == 192 && b == 88 && c == 99) return false
            if (a == 198 && b in 18..19) return false
            if (a == 198 && b == 51 && c == 100) return false
            if (a == 203 && b == 0 && c == 113) return false
            return true
        }
        if (bytes.size == 16) {
            val first = bytes[0].toInt() and 0xff
            val second = bytes[1].toInt() and 0xff
            val third = bytes[2].toInt() and 0xff
            val fourth = bytes[3].toInt() and 0xff
            if ((first and 0xe0) != 0x20) return false
            if (first == 0x20 && second == 0x01 && (third and 0xfe) == 0x00) return false
            if (first == 0x20 && second == 0x01 && third == 0x0d && fourth == 0xb8) return false
            if (first == 0x20 && second == 0x02) return false
            return true
        }
        return false
    }
}

object ShenshiNativeSourcePreset {
    const val PREFERENCE_KEY = "builtin_shenshi_native_source_seeded_v1"
    const val RAW_JSON = """{
  "schema": "tsubaki-manga-source",
  "schemaVersion": "1",
  "name": "绅士漫画（原生）",
  "baseUrl": "https://www.wnacg.buzz",
  "engine": "shenshi-native-v1"
}"""

    fun record(): SourceRecordEntity {
        val bytes = ("[" + RAW_JSON + "]").encodeToByteArray()
        return MangaSourcePackImporter.parse(bytes).first.single()
            .copy(ruleCompatibility = "SHENSHI_NATIVE_V1")
    }
}
