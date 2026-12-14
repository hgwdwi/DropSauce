package io.github.hgwdwi.tsubakireader.next.source

import io.github.hgwdwi.tsubakireader.next.data.SourceRecordEntity
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.CookieJar
import okhttp3.Dns
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup

/**
 * JavaScript-free native implementation of the imported 读漫屋 POST/HTML protocol.
 * The source stays disabled until a user completes the five-stage image acceptance.
 * Requests are HTTPS-only, same-origin for HTML/POST, bounded, cookie-free and redirect-closed.
 */
class DumanwuNativeMangaSourceEngine(
    private val transport: DumanwuTransport = OkHttpDumanwuTransport()
) : MangaSourceEngine {

    override val engineId: String = "manga-native-dumanwu-v1"

    override suspend fun test(source: SourceDescriptor): SourceTestReport {
        val now = System.currentTimeMillis()
        return try {
            val base = config(source)
            val html = transport.request(
                base.toString(), DumanwuHttpMethod.GET, emptyMap(), htmlHeaders(base),
                MAX_HTML_BYTES, DumanwuResponseKind.HTML
            ).decodeToString()
            require(html.isNotBlank()) { "读漫屋首页返回空内容" }
            SourceTestReport(
                sourceId = source.id, family = SourceFamily.MANGA,
                verification = SourceVerification.CONNECTIVITY_PASSED,
                stage = "BASE_URL", checkedAtEpochMs = now,
                safeMessage = "读漫屋站点可连接；搜索、章节和图片仍需完整验收"
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            SourceTestReport(
                sourceId = source.id, family = SourceFamily.MANGA,
                verification = SourceVerification.FAILED,
                stage = "BASE_URL", checkedAtEpochMs = now,
                safeMessage = error.message?.take(180) ?: "读漫屋连接失败"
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
        require(request.page == 1) { "读漫屋当前原生协议只提供单页 POST 搜索" }
        require(request.keyword.isNotBlank() && request.keyword.length <= MAX_QUERY_LENGTH &&
            request.keyword.none { it.isISOControl() }) { "读漫屋搜索关键词无效" }
        val base = config(source)
        val searchUrl = DumanwuNativeSource.searchUrl(base)
        val html = transport.request(
            searchUrl.toString(), DumanwuHttpMethod.POST, mapOf("k" to request.keyword.trim()),
            ajaxHeaders(base, base), MAX_HTML_BYTES, DumanwuResponseKind.HTML
        ).decodeToString()
        val items = DumanwuNativeSource.searchItems(html, searchUrl, base)
        return MangaSearchPage(
            page = 1,
            hits = items.map { item ->
                MangaSearchHit(source.id, item.title, null, item.url, item.coverUrl, item.lastChapter)
            },
            hasNextPage = false
        )
    }

    override suspend fun loadDetail(source: SourceDescriptor, detailUrl: String): MangaDetail {
        val base = config(source)
        val url = DumanwuNativeSource.parseSiteUrl(detailUrl, base)
        val html = getHtml(url, base)
        val info = DumanwuNativeSource.workInfo(html, url, base)
        return MangaDetail(
            sourceId = source.id, title = info.title, description = info.description,
            coverUrl = info.coverUrl, chapterIndexUrl = url.toString(), author = info.author,
            genres = info.tags.orEmpty().split(Regex("[\\s,，、]+"))
                .map(String::trim).filter(String::isNotBlank).distinct()
        )
    }

    override suspend fun loadChapters(source: SourceDescriptor, detail: MangaDetail): List<MangaChapter> {
        require(detail.sourceId == source.id) { "漫画详情不属于当前读漫屋来源" }
        val base = config(source)
        val detailUrl = DumanwuNativeSource.parseSiteUrl(detail.chapterIndexUrl, base)
        val html = getHtml(detailUrl, base)
        val directory = DumanwuNativeSource.chapterDirectory(html, detailUrl, base)
        val combined = ArrayList<Pair<String, String>>(directory.chapters.size)
        combined += directory.chapters
        if (directory.hasMore) {
            val moreRaw = transport.request(
                DumanwuNativeSource.moreChaptersUrl(base).toString(),
                DumanwuHttpMethod.POST, mapOf("id" to directory.workId),
                ajaxHeaders(base, detailUrl), MAX_JSON_BYTES, DumanwuResponseKind.JSON
            ).decodeToString()
            combined += DumanwuNativeSource.moreChapters(moreRaw, directory.workId, base)
        }
        val chapters = combined.distinctBy { it.second }
        require(chapters.isNotEmpty()) { "读漫屋没有返回章节" }
        require(chapters.size <= MAX_CHAPTERS) { "读漫屋章节数量超过安全上限" }
        return chapters.mapIndexed { index, item ->
            MangaChapter(item.first, item.second, index, extractChapterNumber(item.first))
        }
    }

    override suspend fun loadPages(source: SourceDescriptor, chapter: MangaChapter): List<MangaPageRef> {
        val base = config(source)
        val chapterUrl = DumanwuNativeSource.parseSiteUrl(chapter.url, base)
        val html = getHtml(chapterUrl, base)
        val urls = DumanwuNativeSource.pageUrls(html, chapterUrl, base)
        require(urls.size <= MAX_PAGES) { "读漫屋单章图片数量超过安全上限" }
        return urls.mapIndexed { index, url ->
            MangaPageRef(index, url, chapterUrl.toString())
        }
    }

    override suspend fun fetchImage(source: SourceDescriptor, page: MangaPageRef): ByteArray {
        val base = config(source)
        val imageUrl = DumanwuNativeSource.parseImageUrl(page.imageUrl, base)
        val referer = page.referer?.let { DumanwuNativeSource.parseSiteUrl(it, base) } ?: base
        val bytes = transport.request(
            imageUrl.toString(), DumanwuHttpMethod.GET, emptyMap(),
            mapOf("Referer" to referer.toString(), "Accept" to IMAGE_ACCEPT),
            MAX_IMAGE_BYTES, DumanwuResponseKind.IMAGE
        )
        require(bytes.isNotEmpty()) { "读漫屋图片响应为空" }
        return bytes
    }

    private suspend fun getHtml(url: HttpUrl, base: HttpUrl): String =
        transport.request(
            url.toString(), DumanwuHttpMethod.GET, emptyMap(), htmlHeaders(base),
            MAX_HTML_BYTES, DumanwuResponseKind.HTML
        ).decodeToString().also { require(it.isNotBlank()) { "读漫屋页面为空" } }

    private fun config(source: SourceDescriptor): HttpUrl {
        require(supports(source)) { "该来源不是读漫屋原生适配配置" }
        val root = Json.parseToJsonElement(source.rawConfiguration).jsonObject
        val raw = root["baseUrl"]?.jsonPrimitive?.contentOrNull
            ?.takeIf(String::isNotBlank) ?: source.baseUrl
        val configured = DumanwuNativeSource.parseBase(raw)
        val descriptor = DumanwuNativeSource.parseBase(source.baseUrl)
        require(configured == descriptor) { "读漫屋来源地址与原生配置不一致" }
        return configured
    }

    private fun htmlHeaders(base: HttpUrl) = mapOf(
        "Referer" to base.toString(),
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
    )

    private fun ajaxHeaders(base: HttpUrl, referer: HttpUrl) = mapOf(
        "Referer" to referer.toString(), "Origin" to base.toString().trimEnd('/'),
        "Accept" to "text/html,application/xhtml+xml,application/json,text/plain,*/*;q=0.8",
        "X-Requested-With" to "XMLHttpRequest"
    )

    private fun extractChapterNumber(title: String): Float? {
        val match = Regex("(?:第\\s*)?([0-9]+(?:\\.[0-9]+)?)\\s*(?:话|話|章)?").find(title)
            ?: return null
        return match.groupValues[1].toFloatOrNull()?.takeIf { it.isFinite() && it > 0f }
    }

    companion object {
        const val ENGINE_ID = "dumanwu-native-v1"
        private const val MAX_QUERY_LENGTH = 256
        private const val MAX_HTML_BYTES = 1024 * 1024
        private const val MAX_JSON_BYTES = 512 * 1024
        private const val MAX_IMAGE_BYTES = 20 * 1024 * 1024
        private const val MAX_CHAPTERS = 10_000
        private const val MAX_PAGES = 512
        private const val IMAGE_ACCEPT = "image/avif,image/webp,image/apng,image/*,*/*;q=0.8"

        fun supports(source: SourceDescriptor): Boolean = runCatching {
            Json.parseToJsonElement(source.rawConfiguration).jsonObject["engine"]
                ?.jsonPrimitive?.contentOrNull == ENGINE_ID
        }.getOrDefault(false)
    }
}

internal object DumanwuNativeSource {
    private const val MAX_HTML_CHARS = 1024 * 1024
    private const val MAX_JSON_CHARS = 512 * 1024
    private const val MAX_SEARCH_RESULTS = 200
    private const val MAX_CHAPTERS = 10_000
    private const val MAX_PAGES = 512
    private const val ORIGINAL_SOURCE_HOST = "xn--ogt125bh6u.luoyacheng.ip-ddns.com"
    private const val LEGACY_CERT_MISMATCH_HOST = "www.dumanwu1.com"
    private const val CANONICAL_SOURCE_HOST = "www.dumanwu.com"
    private val hostPattern = Regex("^(?:[a-z0-9-]+\\.)*dumanwu(?:1)?\\.com$", RegexOption.IGNORE_CASE)
    private val imageCdnHostPattern = Regex("^p[0-9]+\\.ecombdimg\\.com$", RegexOption.IGNORE_CASE)
    private val idPattern = Regex("[A-Za-z0-9_-]{1,128}")
    private val readerKeys = listOf(
        "smkhy258", "smkd95fv", "md496952", "cdcsdwq", "vbfsa256",
        "cawf151c", "cd56cvda", "8kihnt9", "dso15tlo", "5ko6plhy"
    )

    val defaultBase: HttpUrl = parseBase("https://www.dumanwu.com/")

    data class SearchItem(val title: String, val url: String, val coverUrl: String?, val lastChapter: String?)
    data class WorkInfo(
        val id: String, val title: String, val author: String?, val coverUrl: String?,
        val description: String?, val tags: String?
    )
    data class ChapterDirectory(val workId: String, val chapters: List<Pair<String, String>>, val hasMore: Boolean)

    fun parseBase(raw: String): HttpUrl {
        require(raw.length in 1..2048 && raw.none { it.isISOControl() })
        val url = canonicalizeKnownHost(raw.trim().toHttpUrl())
        require(url.isHttps && url.port == 443 && url.username.isEmpty() && url.password.isEmpty())
        require(url.encodedPath == "/" && url.encodedQuery == null && url.fragment == null)
        require(isAllowedHost(url.host)) { "只允许原始读漫屋地址或 dumanwu.com 镜像域名" }
        return url
    }

    fun isAllowedHost(host: String): Boolean =
        host.equals(ORIGINAL_SOURCE_HOST, true) || hostPattern.matches(host)

    /** ImageX CDN observed serving Dumanwu cover and page images; never accepted as a site host. */
    fun isAllowedImageHost(host: String): Boolean = imageCdnHostPattern.matches(host)

    private fun canonicalizeKnownHost(url: HttpUrl): HttpUrl =
        if (url.host.equals(LEGACY_CERT_MISMATCH_HOST, ignoreCase = true)) {
            url.newBuilder().host(CANONICAL_SOURCE_HOST).build()
        } else {
            url
        }

    fun searchUrl(base: HttpUrl): HttpUrl = base.newBuilder().addPathSegment("s").build()
    fun moreChaptersUrl(base: HttpUrl): HttpUrl = base.newBuilder().addPathSegment("morechapter").build()

    fun parseSiteUrl(raw: String, base: HttpUrl): HttpUrl {
        require(raw.length in 1..8192 && raw.none { it.isISOControl() })
        val url = base.resolve(raw.trim())?.let(::canonicalizeKnownHost) ?: error("读漫屋地址无效")
        requireSiteOrigin(url, base)
        return url
    }

    fun parseImageUrl(raw: String, base: HttpUrl): HttpUrl {
        require(raw.length in 1..8192 && raw.none { it.isISOControl() })
        val url = base.resolve(raw.trim())?.let(::canonicalizeKnownHost) ?: error("读漫屋图片地址无效")
        requireImageOrigin(url, base)
        return url
    }

    fun searchItems(html: String, responseUrl: HttpUrl, base: HttpUrl): List<SearchItem> {
        requireSiteOrigin(responseUrl, base)
        require(html.length in 1..MAX_HTML_CHARS)
        val rows = Jsoup.parse(html, responseUrl.toString()).select(".item-data .itemnar")
        require(rows.size <= MAX_SEARCH_RESULTS)
        return rows.mapNotNull { row ->
            val image = row.selectFirst("img") ?: return@mapNotNull null
            val anchor = row.selectFirst("a:has(img)[href]") ?: row.selectFirst("a[href]")
                ?: return@mapNotNull null
            val title = cleanText(image.attr("alt").ifBlank { anchor.text() }, 300)
            val detail = responseUrl.resolve(anchor.attr("href"))
                ?.let(::canonicalizeKnownHost) ?: error("读漫屋详情地址无效")
            requireSiteOrigin(detail, base)
            val coverRaw = image.attr("data-src").ifBlank { image.attr("src") }
            val cover = coverRaw.takeIf(String::isNotBlank)?.let { parseImageUrl(it, base).toString() }
            val latest = (row.selectFirst("img ~ span") ?: row.selectFirst("span"))
                ?.text()?.let { cleanOptionalText(it, 200) }
            SearchItem(title, detail.toString(), cover, latest)
        }.distinctBy { it.url }
    }

    fun workInfo(html: String, detailUrl: HttpUrl, base: HttpUrl): WorkInfo {
        requireSiteOrigin(detailUrl, base)
        require(html.length in 1..MAX_HTML_CHARS)
        val document = Jsoup.parse(html, detailUrl.toString())
        val metaUrl = document.selectFirst("meta[property=og:url]")?.attr("content")
            ?.takeIf(String::isNotBlank)?.let { raw ->
                detailUrl.resolve(raw)?.let(::canonicalizeKnownHost)
            }
        val idUrl = metaUrl ?: detailUrl
        requireSiteOrigin(idUrl, base)
        val segments = idUrl.encodedPath.trim('/').split('/').filter(String::isNotBlank)
        require(segments.size == 1 && idPattern.matches(segments.single())) { "读漫屋作品 ID 无效" }
        val coverNode = document.selectFirst(".himg img")
        val title = cleanText(
            coverNode?.attr("title").orEmpty().ifBlank { document.selectFirst("h1")?.text().orEmpty() },
            300
        )
        val coverRaw = coverNode?.attr("data-src").orEmpty().ifBlank { coverNode?.attr("src").orEmpty() }
        val cover = coverRaw.takeIf(String::isNotBlank)?.let { parseImageUrl(it, base).toString() }
        val authorNode = document.select("span").firstOrNull {
            it.ownText().trim().matches(Regex("^作\\s*者.*"))
        }
        val author = authorNode?.text()?.replace(Regex("^作\\s*者[\\s：:]*"), "")
            ?.let { cleanOptionalText(it, 200) }
        val description = document.selectFirst(".detinfo .content")?.text()
            ?.let { cleanOptionalText(it, 12_000) }
        val tagsNode = document.select("span").firstOrNull {
            it.ownText().trim().matches(Regex("^标\\s*签.*"))
        }
        val tags = tagsNode?.text()?.replace(Regex("^标\\s*签[\\s：:]*"), "")
            ?.let { cleanOptionalText(it, 1000) }
        return WorkInfo(segments.single(), title, author, cover, description, tags)
    }

    fun chapterDirectory(html: String, detailUrl: HttpUrl, base: HttpUrl): ChapterDirectory {
        requireSiteOrigin(detailUrl, base)
        require(html.length in 1..MAX_HTML_CHARS)
        val info = workInfo(html, detailUrl, base)
        val document = Jsoup.parse(html, detailUrl.toString())
        val anchors = document.select(".chapterlistload ul a[href]")
            .ifEmpty { document.select(".chapterlistload a[href]") }
        val chapters = anchors.mapNotNull { anchor ->
            val url = detailUrl.resolve(anchor.attr("href"))
                ?.let(::canonicalizeKnownHost) ?: error("读漫屋章节地址无效")
            requireSiteOrigin(url, base)
            val parts = url.encodedPath.trim('/').split('/')
            require(parts.size == 2 && parts[0] == info.id && parts[1].endsWith(".html"))
            val title = cleanText(anchor.selectFirst("li")?.text().orEmpty().ifBlank { anchor.text() }, 300)
            title to url.toString()
        }.distinctBy { it.second }
        require(chapters.size <= MAX_CHAPTERS)
        return ChapterDirectory(info.id, chapters, document.selectFirst(".chaplist-more") != null)
    }

    fun moreChapters(raw: String, workId: String, base: HttpUrl): List<Pair<String, String>> {
        require(idPattern.matches(workId) && raw.length in 1..MAX_JSON_CHARS)
        val root = Json.parseToJsonElement(raw) as? JsonObject ?: error("读漫屋更多章节响应无效")
        val code = scalar(root["code"], 20)
        require(code == "200") { "读漫屋没有返回完整章节列表" }
        val data = root["data"] as? JsonArray ?: error("读漫屋缺少更多章节数据")
        require(data.size <= MAX_CHAPTERS)
        return data.map { element ->
            val chapter = element as? JsonObject ?: error("读漫屋章节项目格式无效")
            val id = scalar(chapter["chapterid"], 128)
            require(idPattern.matches(id))
            val title = cleanText(scalar(chapter["chaptername"], 300), 300)
            val url = base.newBuilder().addPathSegment(workId).addPathSegment(id + ".html").build()
            title to url.toString()
        }.distinctBy { it.second }
    }

    fun pageUrls(html: String, chapterUrl: HttpUrl, base: HttpUrl): List<String> {
        requireSiteOrigin(chapterUrl, base)
        require(html.length in 1..MAX_HTML_CHARS)
        val document = Jsoup.parse(html, chapterUrl.toString())
        val reader = document.selectFirst(".readerContainer")
        val urls = if (reader != null) {
            val keyIndex = reader.attr("data-id").toIntOrNull()
                ?: error("读漫屋阅读器缺少有效解密编号")
            val script = document.selectFirst("script:containsData(eval)")?.data()
                ?: error("读漫屋阅读器缺少图片数据脚本")
            val unpacked = unpackReaderScript(script)
            val encoded = Regex("""__c0rst96\\s*=\\s*["']([A-Za-z0-9+/=]+)["']""")
                .find(unpacked)?.groupValues?.get(1)
                ?: error("读漫屋阅读器图片数据字段缺失")
            val decoded = decryptReaderPayload(encoded, keyIndex)
            val array = Json.parseToJsonElement(decoded) as? JsonArray
                ?: error("读漫屋阅读器图片列表不是 JSON 数组")
            array.map { element ->
                val raw = (element as? JsonPrimitive)?.contentOrNull
                    ?: error("读漫屋阅读器图片地址不是字符串")
                parseImageUrl(raw, base).toString()
            }.distinct()
        } else {
            document.select(".main_img img").mapNotNull { image ->
                val raw = sequenceOf(
                    image.attr("data-src"), image.attr("data-original"),
                    image.attr("data-lazy-src"), image.attr("src")
                ).firstOrNull { it.isNotBlank() && !it.startsWith("data:", true) }
                    ?: return@mapNotNull null
                parseImageUrl(raw, base).toString()
            }.distinct()
        }
        require(urls.isNotEmpty()) { "读漫屋章节没有找到图片" }
        require(urls.size <= MAX_PAGES) { "读漫屋单章图片数量超过安全上限" }
        return urls
    }

    /** Unpack Dean Edwards' string-table wrapper; never evaluate the page's JavaScript. */
    private fun unpackReaderScript(script: String): String {
        val left = script.indexOf("}('")
        require(left >= 0) { "读漫屋图片脚本不是受支持的打包格式" }
        val rightMarker = ".split('|'),0,{}))"
        val right = script.indexOf(rightMarker, left + 3)
        require(right > left) { "读漫屋图片脚本结构无效" }
        val packed = script.substring(left + 3, right).replace("\\'", "\"")
        val dataEnd = packed.indexOf("',")
        require(dataEnd >= 0) { "读漫屋图片脚本缺少数据表分隔符" }
        val data = packed.substring(0, dataEnd)
        val dictionaryStart = packed.indexOf('\'', dataEnd + 2)
        val dictionaryEnd = if (dictionaryStart >= 0) packed.indexOf('\'', dictionaryStart + 1) else -1
        require(dictionaryStart >= 0 && dictionaryEnd >= dictionaryStart) {
            "读漫屋图片脚本缺少词典"
        }
        val dictionary = packed.substring(dictionaryStart + 1, dictionaryEnd).split("|")
        return Regex("""\\w+""").replace(data) { match ->
            val index = radix62Index(match.value)
            if (index !in dictionary.indices) match.value
            else dictionary[index].ifEmpty { match.value }
        }
    }

    private fun radix62Index(token: String): Int {
        var value = 0L
        for (character in token) {
            val digit = when (character) {
                in '0'..'9' -> character - '0'
                in 'a'..'z' -> character - 'a' + 10
                in 'A'..'Z' -> character - 'A' + 36
                else -> return -1
            }
            value = value * 62L + digit
            if (value > Int.MAX_VALUE) return -1
        }
        return value.toInt()
    }

    private fun decryptReaderPayload(encoded: String, keyIndex: Int): String {
        require(keyIndex in readerKeys.indices) { "读漫屋阅读器解密编号超出范围" }
        require(encoded.length in 1..MAX_JSON_CHARS) { "读漫屋阅读器加密数据长度无效" }
        val bytes = Base64.getMimeDecoder().decode(encoded)
        val key = readerKeys[keyIndex].encodeToByteArray()
        for (index in bytes.indices) {
            bytes[index] = (bytes[index].toInt() xor key[index % key.size].toInt()).toByte()
        }
        return Base64.getMimeDecoder().decode(bytes).decodeToString()
    }

    fun requireSiteOrigin(url: HttpUrl, base: HttpUrl) {
        require(url.isHttps && url.port == 443 && url.username.isEmpty() &&
            url.password.isEmpty() && url.fragment == null && url.host == base.host) {
            "读漫屋页面禁止跨站跳转"
        }
    }

    fun requireImageOrigin(url: HttpUrl, base: HttpUrl) {
        require(url.isHttps && url.port == 443 && url.username.isEmpty() &&
            url.password.isEmpty() && url.fragment == null &&
            (url.host == base.host || isAllowedImageHost(url.host))) {
            "读漫屋图片域名不在允许范围内"
        }
    }

    private fun scalar(value: JsonElement?, max: Int): String {
        val primitive = value as? JsonPrimitive ?: error("读漫屋 JSON 字段不是标量")
        require(primitive.isString || primitive.content.matches(Regex("[0-9]{1,128}")))
        return cleanText(primitive.content, max)
    }

    private fun cleanText(raw: String, max: Int): String {
        val value = raw.trim()
        require(value.isNotBlank() && value.length <= max && value.none { it.isISOControl() })
        return value
    }

    private fun cleanOptionalText(raw: String, max: Int): String? =
        raw.trim().takeIf(String::isNotBlank)?.let { cleanText(it, max) }
}

enum class DumanwuHttpMethod { GET, POST }
enum class DumanwuResponseKind { HTML, JSON, IMAGE }

interface DumanwuTransport {
    suspend fun request(
        url: String,
        method: DumanwuHttpMethod,
        fields: Map<String, String>,
        headers: Map<String, String>,
        maxBytes: Int,
        responseKind: DumanwuResponseKind
    ): ByteArray
}

/** Cookie-free, HTTPS-only transport with no automatic redirects and bounded response reads. */
class OkHttpDumanwuTransport(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(CookieJar.NO_COOKIES)
        .dns(DumanwuPublicDns)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(35, TimeUnit.SECONDS)
        .build()
) : DumanwuTransport {

    override suspend fun request(
        url: String,
        method: DumanwuHttpMethod,
        fields: Map<String, String>,
        headers: Map<String, String>,
        maxBytes: Int,
        responseKind: DumanwuResponseKind
    ): ByteArray = withContext(Dispatchers.IO) {
        require(maxBytes in 1..MAX_RESPONSE_BYTES)
        val requestUrl = url.toHttpUrl()
        val allowedRequestHost = DumanwuNativeSource.isAllowedHost(requestUrl.host) ||
            (responseKind == DumanwuResponseKind.IMAGE &&
                DumanwuNativeSource.isAllowedImageHost(requestUrl.host))
        require(requestUrl.isHttps && requestUrl.port == 443 && requestUrl.username.isEmpty() &&
            requestUrl.password.isEmpty() && requestUrl.fragment == null && allowedRequestHost) {
            "读漫屋请求地址不安全"
        }
        require((method == DumanwuHttpMethod.GET && fields.isEmpty()) ||
            (method == DumanwuHttpMethod.POST && fields.isNotEmpty() && fields.size <= 8)) {
            "读漫屋请求参数无效"
        }
        headers.forEach { (name, value) ->
            require(name.matches(Regex("[A-Za-z0-9-]{1,64}")) &&
                value.length <= 2048 && value.none { it.isISOControl() }) { "读漫屋请求头无效" }
        }
        headers["Referer"]?.let { raw ->
            val referer = raw.toHttpUrl()
            require(referer.isHttps && referer.port == 443 && referer.username.isEmpty() &&
                referer.password.isEmpty() && DumanwuNativeSource.isAllowedHost(referer.host)) {
                "读漫屋 Referer 地址无效"
            }
        }
        val accept = when (responseKind) {
            DumanwuResponseKind.HTML -> "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
            DumanwuResponseKind.JSON -> "application/json,text/plain,text/html;q=0.8"
            DumanwuResponseKind.IMAGE -> "image/avif,image/webp,image/apng,image/*,*/*;q=0.8"
        }
        val builder = Request.Builder().url(requestUrl)
            .header("User-Agent", USER_AGENT)
            .header("Accept", accept)
            .header("Accept-Language", "zh-CN,zh;q=0.9,en-US;q=0.8,en;q=0.7")
            .header("Cache-Control", "no-cache")
        headers.forEach { (name, value) -> builder.header(name, value) }
        when (method) {
            DumanwuHttpMethod.GET -> builder.get()
            DumanwuHttpMethod.POST -> {
                val form = FormBody.Builder().apply {
                    fields.forEach { (key, value) ->
                        require(key.matches(Regex("[A-Za-z0-9_-]{1,64}")) &&
                            value.length <= 512 && value.none { it.isISOControl() })
                        add(key, value)
                    }
                }.build()
                builder.header("X-Requested-With", "XMLHttpRequest").post(form)
            }
        }
        DumanwuRequestPacing.awaitTurn()
        client.newCall(builder.build()).execute().use { response ->
            require(response.code == 200) { "读漫屋 HTTP " + response.code }
            require(response.request.url == requestUrl && response.header("Content-Range") == null)
            val body = requireNotNull(response.body) { "读漫屋响应内容为空" }
            val media = body.contentType()
            val mime = media?.let { it.type + "/" + it.subtype }?.lowercase().orEmpty()
            val accepted = when (responseKind) {
                DumanwuResponseKind.HTML -> mime == "text/html" || mime == "application/xhtml+xml"
                DumanwuResponseKind.JSON -> mime == "application/json" || mime == "text/plain" ||
                    mime == "text/html" || mime.endsWith("+json")
                DumanwuResponseKind.IMAGE -> mime.startsWith("image/") || mime == "application/octet-stream"
            }
            require(accepted) { "读漫屋响应类型不符合预期" }
            val declared = body.contentLength()
            require(declared != 0L && (declared < 0L || declared <= maxBytes.toLong())) {
                "读漫屋响应超过大小限制"
            }
            val output = ByteArrayOutputStream(if (declared > 0L) minOf(declared.toInt(), 8192) else 8192)
            body.byteStream().use { input ->
                val buffer = ByteArray(8192)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    require(output.size() <= maxBytes - count) { "读漫屋响应超过大小限制" }
                    output.write(buffer, 0, count)
                }
            }
            if (declared >= 0L) require(output.size().toLong() == declared) { "读漫屋响应长度不完整" }
            require(output.size() > 0) { "读漫屋响应为空" }
            output.toByteArray()
        }
    }

    private companion object {
        const val MAX_RESPONSE_BYTES = 20 * 1024 * 1024
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36 Edg/133.0.0.0"
    }
}

private object DumanwuRequestPacing {
    private const val MIN_INTERVAL_MS = 200L
    private val mutex = Mutex()
    private var lastRequestNanos = 0L

    suspend fun awaitTurn() = mutex.withLock {
        val elapsedMs = (System.nanoTime() - lastRequestNanos) / 1_000_000L
        val waitMs = MIN_INTERVAL_MS - elapsedMs
        if (lastRequestNanos != 0L && waitMs > 0L) delay(waitMs)
        lastRequestNanos = System.nanoTime()
    }
}

private object DumanwuPublicDns : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val addresses = Dns.SYSTEM.lookup(hostname)
        if (addresses.isEmpty() || addresses.any { !isPublic(it) }) {
            throw UnknownHostException("读漫屋域名解析到非公网地址")
        }
        return addresses
    }

    private fun isPublic(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
            address.isSiteLocalAddress || address.isMulticastAddress) return false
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

object DumanwuNativeSourcePreset {
    const val PREFERENCE_KEY = "builtin_dumanwu_native_source_seeded_v1"
    const val RAW_JSON = """{
  "schema": "tsubaki-manga-source",
  "schemaVersion": "1",
  "name": "读漫屋（原生）",
  "baseUrl": "https://www.dumanwu.com",
  "engine": "dumanwu-native-v1"
}"""

    fun record(): SourceRecordEntity {
        val bytes = ("[" + RAW_JSON + "]").encodeToByteArray()
        return MangaSourcePackImporter.parse(bytes).first.single()
            .copy(ruleCompatibility = "DUMANWU_NATIVE_V1")
    }
}

/** Pure migration planner for the built-in source's retired TLS alias. */
internal object DumanwuNativeSourceReconciler {
    data class Plan(
        val insert: SourceRecordEntity? = null,
        val update: SourceRecordEntity? = null
    )

    fun plan(
        existingRecords: List<SourceRecordEntity>,
        preset: SourceRecordEntity
    ): Plan {
        val existing = existingRecords.firstOrNull {
            it.ruleCompatibility == preset.ruleCompatibility && it.name == preset.name
        } ?: return Plan(insert = preset)

        val definitionChanged = existing.sourceKey != preset.sourceKey ||
            existing.sourceUrl != preset.sourceUrl ||
            existing.rawJson != preset.rawJson ||
            existing.sourcePackHash != preset.sourcePackHash
        if (!definitionChanged) return Plan()

        // Keep the database primary key so library records retain their sourceId reference.
        // A changed endpoint invalidates the old acceptance and must never auto-enable the source.
        return Plan(update = existing.copy(
            sourceKey = preset.sourceKey,
            sourceUrl = preset.sourceUrl,
            rawJson = preset.rawJson,
            sourcePackHash = preset.sourcePackHash,
            enabled = false,
            verificationState = "IMPORTED_UNVERIFIED",
            mangaAcceptanceJson = ""
        ))
    }
}
