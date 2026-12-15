package io.github.hgwdwi.tsubakireader.next.source

import java.io.ByteArrayOutputStream
import io.github.hgwdwi.tsubakireader.next.data.SourceRecordEntity
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup

/**
 * Native adapters for the public Copy Manga and ReLa Manga APIs.
 *
 * Protocol shapes are independently implemented from the public Apache-2.0
 * Keiyoushi extension sources. No extension APK, JavaScript, login, or paywall
 * bypass is used. ReLa's free catalogue is requested explicitly and locked
 * chapters return no pages.
 */
class CopyApiNativeMangaSourceEngine(
    private val transport: NativeMangaApiTransport = OkHttpNativeMangaApiTransport()
) : MangaSourceEngine {

    override val engineId: String = "manga-native-copy-api-v1"

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
    }

    override suspend fun test(source: SourceDescriptor): SourceTestReport {
        val now = System.currentTimeMillis()
        return runCatching {
            val config = config(source)
            val page = getComics(config, page = 1, ordering = "-popular", theme = null)
            SourceTestReport(
                sourceId = source.id,
                family = SourceFamily.MANGA,
                verification = SourceVerification.CONNECTIVITY_PASSED,
                stage = "API",
                checkedAtEpochMs = now,
                safeMessage = config.provider.displayName + " API 可连接；搜索、章节和图片仍需完整验收"
            )
        }.getOrElse { error ->
            SourceTestReport(
                sourceId = source.id,
                family = SourceFamily.MANGA,
                verification = SourceVerification.FAILED,
                stage = "API",
                checkedAtEpochMs = now,
                safeMessage = error.message?.take(180) ?: "漫画 API 连接失败"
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
        require(request.page in 1..MAX_SEARCH_PAGES) { "搜索页码超出安全范围" }
        require(request.keyword.length <= MAX_KEYWORD_LENGTH) { "搜索关键词过长" }
        val config = config(source)
        val keyword = request.keyword.trim()
        val page = if (keyword.isBlank()) {
            val (ordering, theme) = filterSelection(request.filters)
            getComics(config, request.page, ordering, theme)
        } else {
            api<CopyApiComicListDto>(
                config,
                "search/comic",
                listOf(
                    "platform" to "1",
                    "q" to keyword,
                    "q_type" to "",
                    "limit" to PAGE_SIZE.toString(),
                    "offset" to ((request.page - 1) * PAGE_SIZE).toString()
                )
            )
        }
        return page.toSearchPage(source.id, request.page, config)
    }

    override suspend fun browsePage(
        source: SourceDescriptor,
        request: MangaBrowseRequest
    ): MangaSearchPage {
        require(request.mode != MangaDiscoveryMode.SEARCH) { "搜索模式必须使用 searchPage" }
        require(request.page in 1..MAX_SEARCH_PAGES) { "浏览页码超出安全范围" }
        val config = config(source)
        val ordering = when (request.mode) {
            MangaDiscoveryMode.POPULAR -> "-popular"
            MangaDiscoveryMode.LATEST -> "-datetime_updated"
            MangaDiscoveryMode.SEARCH -> error("unreachable")
        }
        return getComics(config, request.page, ordering, null)
            .toSearchPage(source.id, request.page, config)
    }

    override suspend fun loadFilters(
        source: SourceDescriptor
    ): List<MangaSourceFilterDescriptor> {
        config(source)
        return listOf(
            MangaSourceFilterDescriptor(
                index = 0,
                name = "排序",
                kind = MangaSourceFilterKind.SORT,
                options = listOf("更新时间", "热度"),
                initialValue = "0|false"
            ),
            MangaSourceFilterDescriptor(
                index = 1,
                name = "题材",
                kind = MangaSourceFilterKind.SELECT,
                options = THEMES.map { it.label },
                initialValue = "0"
            )
        )
    }

    override suspend fun loadDetail(
        source: SourceDescriptor,
        detailUrl: String
    ): MangaDetail {
        val config = config(source)
        val pathWord = parseComicPathWord(config, detailUrl)
        val details = getComic(config, pathWord)
        return details.comic.toDetail(source.id, config, detailUrl)
    }

    override suspend fun loadChapters(
        source: SourceDescriptor,
        detail: MangaDetail
    ): List<MangaChapter> {
        val config = config(source)
        val pathWord = parseComicPathWord(config, detail.chapterIndexUrl)
        val details = getComic(config, pathWord)
        require(details.groups.isNotEmpty()) { "漫画详情没有可读取的章节分组" }

        val output = ArrayList<MangaChapter>()
        details.groups.values.forEach { group ->
            require(isSafePathWord(group.pathWord)) { "章节分组标识无效" }
            val groupChapters = ArrayList<CopyApiChapterDto>()
            var offset = 0
            var total = Int.MAX_VALUE
            while (offset < total) {
                require(output.size + groupChapters.size < MAX_CHAPTERS) {
                    "章节数量超过 2000 条安全上限"
                }
                val page = api<CopyApiChapterListDto>(
                    config,
                    "comic/$pathWord/group/${group.pathWord}/chapters",
                    listOf(
                        "limit" to CHAPTER_PAGE_SIZE.toString(),
                        "offset" to offset.toString()
                    )
                )
                total = page.total.coerceAtLeast(0)
                require(total <= MAX_CHAPTERS) { "来源章节总量超过 2000 条安全上限" }
                if (page.list.isEmpty()) break
                page.list.forEach { chapter ->
                    require(isSafePathWord(chapter.uuid) && isSafePathWord(chapter.comicPathWord)) {
                        "章节标识无效"
                    }
                }
                require(output.size + groupChapters.size + page.list.size <= MAX_CHAPTERS) {
                    "来源章节总量超过 2000 条安全上限"
                }
                groupChapters += page.list
                offset += page.list.size
                if (offset >= total) break
            }
            groupChapters.asReversed().forEach { chapter ->
                output += chapter.toMangaChapter(
                    group = group,
                    config = config,
                    order = output.size
                )
            }
        }
        return output.distinctBy { it.url }
            .mapIndexed { index, chapter -> chapter.copy(order = index) }
    }

    override suspend fun loadPages(
        source: SourceDescriptor,
        chapter: MangaChapter
    ): List<MangaPageRef> {
        val config = config(source)
        val identifiers = parseChapterIdentifiers(config, chapter.url)
        val imageDtos = when (config.provider) {
            Provider.COPY -> loadCopyMangaImages(config, chapter.url)
            Provider.RELA -> {
                val result = api<CopyApiChapterResultDto>(
                    config,
                    "comic/${identifiers.first}/chapter/${identifiers.second}",
                    listOf("platform" to "1")
                )
                if (result.isLock) return emptyList()
                result.chapter.contents
            }
        }
        require(imageDtos.size <= MAX_PAGES) { "单章图片数量超过 500 张安全上限" }
        val referer = chapter.url
        return imageDtos.mapIndexed { index, image ->
            MangaPageRef(
                pageNumber = index,
                imageUrl = safePublicHttpsUrl(config.baseUrl, image.url),
                referer = referer
            )
        }
    }

    override suspend fun fetchImage(
        source: SourceDescriptor,
        page: MangaPageRef
    ): ByteArray {
        val config = config(source)
        val imageUrl = safePublicHttpsUrl(config.baseUrl, page.imageUrl)
        val referer = page.referer?.let { safeSourcePageUrl(config, it) }
            ?: config.baseUrl.toString()
        return transport.get(
            imageUrl,
            mapOf(
                "Referer" to referer,
                "Accept" to "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8"
            ),
            MAX_IMAGE_BYTES
        )
    }

    private suspend fun getComics(
        config: Config,
        page: Int,
        ordering: String,
        theme: String?
    ): CopyApiComicListDto {
        val query = buildList {
            if (config.provider == Provider.RELA) add("free_type" to "1")
            add("ordering" to ordering)
            if (theme != null) add("theme" to theme)
            add("limit" to PAGE_SIZE.toString())
            add("offset" to ((page - 1) * PAGE_SIZE).toString())
        }
        return api(config, "comics", query)
    }

    private suspend fun getComic(config: Config, pathWord: String): CopyApiComicDetailsDto =
        api(config, "comic2/$pathWord", listOf("platform" to "1"))

    private suspend fun loadCopyMangaImages(config: Config, chapterUrl: String): List<CopyApiImageDto> {
        val desktopHeaders = mapOf(
            "Referer" to config.baseUrl.newBuilder().encodedPath("/").build().toString(),
            "User-Agent" to DESKTOP_USER_AGENT,
            "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
        )
        val html = transport.get(chapterUrl, desktopHeaders, MAX_HTML_BYTES).decodeToString()
        val document = Jsoup.parse(html, chapterUrl)
        val script = document.select("script")
            .firstOrNull { it.data().contains("contentKey") }
            ?.data()
            .orEmpty()
            .ifBlank { html }
        val key = KEY_REGEX.find(script)?.groupValues?.getOrNull(1)
            ?: throw MangaSourceException("COPY_PAGE_KEY", "拷贝漫画章节缺少图片解密参数")
        val contentKey = CONTENT_KEY_REGEX.find(script)?.groupValues?.getOrNull(1)
            ?: throw MangaSourceException("COPY_PAGE_KEY", "拷贝漫画章节缺少图片内容密钥")
        if (contentKey.isBlank()) return emptyList()
        val decoded = decryptCopyMangaPayload(key, contentKey)
        val images = runCatching { json.decodeFromString<List<CopyApiImageDto>>(decoded) }
            .getOrElse { throw MangaSourceException("COPY_PAGE_PARSE", "拷贝漫画图片列表格式无效") }
        return images
    }

    private fun decryptCopyMangaPayload(key: String, contentKey: String): String {
        val keyBytes = key.toByteArray(Charsets.UTF_8)
        require(keyBytes.size == 16 || keyBytes.size == 24 || keyBytes.size == 32) {
            "拷贝漫画 AES 密钥长度无效"
        }
        require(contentKey.length > 16 && contentKey.length % 2 == 0) {
            "拷贝漫画加密图片数据长度无效"
        }
        val iv = contentKey.substring(0, 16).toByteArray(Charsets.UTF_8)
        val cipherHex = contentKey.substring(16)
        require(cipherHex.matches(Regex("[0-9a-fA-F]+")) && cipherHex.length % 2 == 0) {
            "拷贝漫画加密图片数据不是有效十六进制"
        }
        val encrypted = ByteArray(cipherHex.length / 2) { index ->
            cipherHex.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(keyBytes, "AES"),
            IvParameterSpec(iv)
        )
        return cipher.doFinal(encrypted).decodeToString()
    }

    private suspend inline fun <reified T> api(
        config: Config,
        path: String,
        query: List<Pair<String, String>>
    ): T {
        val url = API_URLS.getValue(config.provider).toHttpUrl().newBuilder()
            .addPathSegments(path.trim('/'))
            .apply { query.forEach { (name, value) -> addQueryParameter(name, value) } }
            .build()
            .toString()
        val headers = apiHeaders(config)
        val raw = transport.get(url, headers, MAX_API_BYTES).decodeToString()
        val envelope = runCatching { json.decodeFromString<CopyApiEnvelope>(raw) }
            .getOrElse { throw MangaSourceException("API_PARSE", "漫画 API 返回了无法识别的数据") }
        if (envelope.code != 200) {
            throw MangaSourceException("API", "漫画 API 返回错误：" + envelope.message.take(100))
        }
        return runCatching { json.decodeFromJsonElement<T>(envelope.results) }
            .getOrElse { throw MangaSourceException("API_PARSE", "漫画 API 数据结构与适配器不匹配") }
    }

    private fun apiHeaders(config: Config): Map<String, String> = buildMap {
        put("Referer", config.baseUrl.newBuilder().encodedPath("/").build().toString())
        put("Origin", config.baseUrl.newBuilder().encodedPath("/").build().toString().trimEnd('/'))
        put("Accept", "application/json, text/plain, */*")
        put("X-Requested-With", "XMLHttpRequest")
        put("platform", "1")
        if (config.provider == Provider.COPY) put("version", COPY_WEB_VERSION)
    }

    private fun filterSelection(filters: List<MangaSourceFilterValue>): Pair<String, String?> {
        val sort = filters.firstOrNull { it.index == 0 }?.value.orEmpty()
        val sortParts = sort.split('|', limit = 2)
        val sortIndex = sortParts.firstOrNull()?.toIntOrNull()?.coerceIn(0, SORTS.lastIndex) ?: 0
        val ascending = sortParts.getOrNull(1)?.toBooleanStrictOrNull() ?: false
        val ordering = (if (ascending) "" else "-") + SORTS[sortIndex]
        val themeIndex = filters.firstOrNull { it.index == 1 }?.value?.toIntOrNull()
            ?.coerceIn(0, THEMES.lastIndex) ?: 0
        return ordering to THEMES[themeIndex].slug
    }

    private fun config(source: SourceDescriptor): Config {
        val root = runCatching {
            json.parseToJsonElement(source.rawConfiguration).jsonObject
        }.getOrElse { throw MangaSourceException("CONFIG", "漫画来源配置不是有效 JSON") }
        require(root["schema"]?.jsonPrimitive?.contentOrNull == "tsubaki-manga-source") {
            "来源不是椿阅原生漫画格式"
        }
        require(root["schemaVersion"]?.jsonPrimitive?.contentOrNull == "1") {
            "漫画来源 schemaVersion 不受支持"
        }
        val provider = when (root["engine"]?.jsonPrimitive?.contentOrNull) {
            COPY_ENGINE_ID -> Provider.COPY
            RELA_ENGINE_ID -> Provider.RELA
            else -> throw MangaSourceException("CONFIG", "该来源不是拷贝漫画或热辣漫画原生适配器")
        }
        val rawBaseUrl = root["baseUrl"]?.jsonPrimitive?.contentOrNull
            ?.takeIf(String::isNotBlank) ?: source.baseUrl
        val baseUrl = runCatching { rawBaseUrl.toHttpUrl() }
            .getOrElse { throw MangaSourceException("CONFIG", "漫画来源地址无效") }
        require(baseUrl.isHttps && baseUrl.port == 443 && baseUrl.username.isEmpty() && baseUrl.password.isEmpty()) {
            "漫画来源必须使用 HTTPS 标准端口"
        }
        require(baseUrl.encodedPath == "/" && baseUrl.query == null && baseUrl.fragment == null) {
            "漫画来源地址必须是站点根地址"
        }
        val allowed = if (provider == Provider.COPY) COPY_DOMAINS else RELA_DOMAINS
        require(allowed.any { baseUrl.host == it || baseUrl.host.endsWith(".$it") }) {
            "漫画来源域名不在该适配器允许列表中"
        }
        return Config(provider, baseUrl)
    }

    private fun parseComicPathWord(config: Config, rawUrl: String): String {
        val url = safeSourcePageUrl(config, rawUrl).toHttpUrl()
        val segments = url.pathSegments.filter(String::isNotBlank)
        val pathWord = when (config.provider) {
            Provider.COPY -> when {
                segments.firstOrNull() == "comic" -> segments.getOrNull(1)
                segments.firstOrNull() == "h5" && segments.getOrNull(1) == "details" ->
                    segments.getOrNull(3)
                segments.firstOrNull() == "h5" && segments.getOrNull(1) == "comicContent" ->
                    segments.getOrNull(2)
                else -> null
            }
            Provider.RELA -> when {
                segments.firstOrNull() == "comic" -> segments.getOrNull(1)
                segments.firstOrNull() == "v2h5" && segments.getOrNull(1) == "details" ->
                    segments.getOrNull(3)
                segments.firstOrNull() == "v2h5" && segments.getOrNull(1) == "comicContent" ->
                    segments.getOrNull(2)
                else -> null
            }
        }
        return pathWord?.takeIf(::isSafePathWord)
            ?: throw MangaSourceException("DETAIL_URL", "漫画详情链接格式不受支持")
    }

    private fun parseChapterIdentifiers(config: Config, rawUrl: String): Pair<String, String> {
        val url = safeSourcePageUrl(config, rawUrl).toHttpUrl()
        val segments = url.pathSegments.filter(String::isNotBlank)
        val values = when (config.provider) {
            Provider.COPY -> {
                val index = segments.indexOf("comic")
                if (index >= 0 && segments.getOrNull(index + 2) == "chapter") {
                    segments.getOrNull(index + 1) to segments.getOrNull(index + 3)
                } else null
            }
            Provider.RELA -> {
                val index = segments.indexOf("comicContent")
                if (index >= 0) {
                    segments.getOrNull(index + 1) to segments.getOrNull(index + 2)
                } else {
                    val comicIndex = segments.indexOf("comic")
                    if (comicIndex >= 0 && segments.getOrNull(comicIndex + 2) == "chapter") {
                        segments.getOrNull(comicIndex + 1) to segments.getOrNull(comicIndex + 3)
                    } else null
                }
            }
        } ?: throw MangaSourceException("CHAPTER_URL", "漫画章节链接格式不受支持")
        val pathWord = values.first.orEmpty()
        val uuid = values.second.orEmpty()
        require(isSafePathWord(pathWord) && isSafePathWord(uuid)) { "漫画章节标识无效" }
        return pathWord to uuid
    }

    private fun safeSourcePageUrl(config: Config, raw: String): String {
        val url = runCatching { config.baseUrl.resolve(raw) }
            .getOrNull() ?: throw MangaSourceException("URL", "来源页面链接无效")
        require(url.isHttps && url.port == 443 && url.username.isEmpty() && url.password.isEmpty()) {
            "来源页面链接必须使用 HTTPS"
        }
        val allowed = if (config.provider == Provider.COPY) COPY_DOMAINS else RELA_DOMAINS
        require(allowed.any { url.host == it || url.host.endsWith(".$it") }) {
            "来源页面链接跳出了允许的站点域名"
        }
        return url.toString()
    }

    internal data class Config(
        val provider: Provider,
        val baseUrl: HttpUrl
    ) {
        fun detailUrl(pathWord: String): String = when (provider) {
            Provider.COPY -> baseUrl.newBuilder()
                .addPathSegment("comic").addPathSegment(pathWord).build().toString()
            Provider.RELA -> baseUrl.newBuilder()
                .addPathSegment("v2h5").addPathSegment("details")
                .addPathSegment("comic").addPathSegment(pathWord).build().toString()
        }

        fun chapterUrl(pathWord: String, uuid: String): String = when (provider) {
            Provider.COPY -> baseUrl.newBuilder()
                .addPathSegment("comic").addPathSegment(pathWord)
                .addPathSegment("chapter").addPathSegment(uuid).build().toString()
            Provider.RELA -> baseUrl.newBuilder()
                .addPathSegment("v2h5").addPathSegment("comicContent")
                .addPathSegment(pathWord).addPathSegment(uuid).build().toString()
        }

        fun safeImageUrl(raw: String): String = safePublicHttpsUrl(baseUrl, raw)
    }

    internal enum class Provider(val displayName: String) {
        COPY("拷贝漫画"),
        RELA("热辣漫画")
    }

    private data class Theme(val label: String, val slug: String?)

    companion object {
        private const val COPY_ENGINE_ID = "copy-manga-native-v1"
        private const val RELA_ENGINE_ID = "rela-manga-native-v1"
        private const val PAGE_SIZE = 30
        private const val CHAPTER_PAGE_SIZE = 500
        private const val MAX_SEARCH_PAGES = 200
        private const val MAX_SEARCH_RESULTS = 100
        private const val MAX_CHAPTERS = 2_000
        private const val MAX_PAGES = 500
        private const val MAX_KEYWORD_LENGTH = 100
        private const val MAX_API_BYTES = 4 * 1024 * 1024
        private const val MAX_HTML_BYTES = 4 * 1024 * 1024
        private const val MAX_IMAGE_BYTES = 20 * 1024 * 1024
        private const val COPY_WEB_VERSION = "2026.10.16"
        private const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

        private val COPY_DOMAINS = setOf(
            "mangacopy.com", "copy4000.com", "copy5000.com", "copy20.com", "copymanga.fun"
        )
        private val RELA_DOMAINS = setOf("2024manga.com", "manga2026.xyz")
        private val API_URLS = mapOf(
            Provider.COPY to "https://api.copy4000.com/api/v3",
            Provider.RELA to "https://api.manga2026.xyz/api/v3"
        )
        private val SORTS = listOf("datetime_updated", "popular")
        private val THEMES = listOf(
            Theme("全部", null),
            Theme("爱情", "aiqing"),
            Theme("欢乐向", "huanlexiang"),
            Theme("冒险", "maoxian"),
            Theme("奇幻", "qihuan"),
            Theme("百合", "baihe"),
            Theme("校园", "xiaoyuan"),
            Theme("科幻", "kehuan"),
            Theme("东方", "dongfang"),
            Theme("耽美", "danmei"),
            Theme("格斗", "gedou"),
            Theme("TL", "teenslove"),
            Theme("生活", "shenghuo"),
            Theme("轻小说", "qingxiaoshuo"),
            Theme("其他", "qita"),
            Theme("悬疑", "xuanyi"),
            Theme("萌系", "mengxi"),
            Theme("神鬼", "shengui"),
            Theme("职场", "zhichang"),
            Theme("治愈", "zhiyu"),
            Theme("节操", "jiecao")
        )
        private val KEY_REGEX = Regex("""var\s+cct\s*=\s*'([^']*)'""")
        private val CONTENT_KEY_REGEX = Regex("""var\s+contentKey\s*=\s*'([^']*)'""")

        fun supports(source: SourceDescriptor): Boolean = runCatching {
            val engine = Json.parseToJsonElement(source.rawConfiguration).jsonObject["engine"]
                ?.jsonPrimitive?.contentOrNull
            engine == COPY_ENGINE_ID || engine == RELA_ENGINE_ID
        }.getOrDefault(false)
    }
}

object NativeCopyApiMangaSourcePresets {
    const val PREFERENCE_KEY = "builtin_native_copy_api_manga_sources_seeded_v1"

    const val COPY_RAW_JSON = """{
  "schema": "tsubaki-manga-source",
  "schemaVersion": "1",
  "name": "拷贝漫画（原生）",
  "baseUrl": "https://www.mangacopy.com",
  "engine": "copy-manga-native-v1"
}"""

    const val RELA_RAW_JSON = """{
  "schema": "tsubaki-manga-source",
  "schemaVersion": "1",
  "name": "热辣漫画（原生）",
  "baseUrl": "https://m.2024manga.com",
  "engine": "rela-manga-native-v1"
}"""

    fun records(): List<SourceRecordEntity> {
        val bytes = ("[" + COPY_RAW_JSON + "," + RELA_RAW_JSON + "]").encodeToByteArray()
        return MangaSourcePackImporter.parse(bytes).first.map { record ->
            val compatibility = when {
                record.name.startsWith("拷贝漫画") -> "COPY_API_NATIVE_V1"
                else -> "RELA_API_NATIVE_V1"
            }
            record.copy(ruleCompatibility = compatibility)
        }
    }
}

interface NativeMangaApiTransport {
    suspend fun get(url: String, headers: Map<String, String>, maxBytes: Int): ByteArray
}

class OkHttpNativeMangaApiTransport(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(false)
        .build()
) : NativeMangaApiTransport {
    override suspend fun get(
        url: String,
        headers: Map<String, String>,
        maxBytes: Int
    ): ByteArray = withContext(Dispatchers.IO) {
        require(maxBytes in 1..(32 * 1024 * 1024)) { "响应大小限制无效" }
        val requestUrl = url.toHttpUrl()
        require(requestUrl.isHttps && requestUrl.port == 443) { "原生漫画请求必须使用 HTTPS" }
        val request = Request.Builder()
            .url(requestUrl)
            .apply {
                headers.forEach { (name, value) ->
                    if (name.isNotBlank() && value.isNotBlank()) header(name, value)
                }
                if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
                    header(
                        "User-Agent",
                        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36"
                    )
                }
            }
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            require(response.request.url.isHttps && response.request.url.port == 443) {
                "重定向禁止降级到 HTTP 或非标准端口"
            }
            if (!response.isSuccessful) {
                throw MangaSourceException(
                    "HTTP",
                    "HTTP ${response.code}：${response.request.url.host}"
                )
            }
            val body = response.body
            require(body.contentLength() <= maxBytes) { "响应超过大小限制" }
            val output = ByteArrayOutputStream()
            body.byteStream().use { input ->
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= maxBytes) { "响应超过大小限制" }
                    output.write(buffer, 0, count)
                }
            }
            output.toByteArray()
        }
    }
}

@Serializable
private data class CopyApiEnvelope(
    val code: Int,
    val message: String = "",
    val results: JsonElement
)

@Serializable
private data class CopyApiComicListDto(
    val list: List<CopyApiComicDto> = emptyList(),
    val total: Int = 0,
    val offset: Int = 0
) {
    fun toSearchPage(sourceId: String, page: Int, config: CopyApiNativeMangaSourceEngine.Config): MangaSearchPage {
        require(list.size <= 100) { "列表结果超过安全上限" }
        return MangaSearchPage(
            page = page,
            hits = list.map { it.toSearchHit(sourceId, config) },
            hasNextPage = offset + list.size < total
        )
    }
}

@Serializable
private data class CopyApiComicDetailsDto(
    val comic: CopyApiComicDto,
    val groups: Map<String, CopyApiGroupDto> = emptyMap()
)

@Serializable
private data class CopyApiComicDto(
    private val name: String,
    @SerialName("path_word") private val pathWord: String,
    private val cover: String? = null,
    private val alias: String? = null,
    private val author: List<CopyApiTagDto> = emptyList(),
    private val theme: List<CopyApiTagDto> = emptyList(),
    private val females: List<CopyApiTagDto> = emptyList(),
    private val males: List<CopyApiTagDto> = emptyList(),
    private val brief: String? = null,
    private val status: CopyApiValueDto? = null,
    private val region: CopyApiValueDto? = null,
    private val restrict: CopyApiValueDto? = null
) {
    fun toSearchHit(sourceId: String, config: CopyApiNativeMangaSourceEngine.Config) = MangaSearchHit(
        sourceId = sourceId,
        title = name,
        author = author.joinToString { it.name }.ifEmpty { null },
        detailUrl = config.detailUrl(pathWord),
        coverUrl = cover?.let { config.safeImageUrl(it) },
        latestChapter = null
    )

    fun toDetail(
        sourceId: String,
        config: CopyApiNativeMangaSourceEngine.Config,
        detailUrl: String
    ) = MangaDetail(
        sourceId = sourceId,
        title = name,
        description = buildString {
            listOf(region?.display, restrict?.display, brief).filterNotNull()
                .map(String::trim).filter(String::isNotBlank).forEach { append(it).append('\n') }
            val aliases = alias.orEmpty().split(',').map(String::trim)
                .filter { it.isNotBlank() && it != name }
            if (aliases.isNotEmpty()) append("别名：").append(aliases.joinToString("、"))
        }.trim().ifBlank { null },
        coverUrl = cover?.let { config.safeImageUrl(it) },
        chapterIndexUrl = detailUrl,
        author = author.joinToString { it.name }.ifEmpty { null },
        genres = (theme + females + males).map { it.name }.distinct(),
        status = when (status?.value) {
            0 -> "连载中"
            1 -> "已完结"
            else -> null
        },
        alternativeTitles = alias.orEmpty().split(',').map(String::trim)
            .filter { it.isNotBlank() && it != name }
    )
}

@Serializable
private data class CopyApiTagDto(val name: String)

@Serializable
private data class CopyApiValueDto(val value: Int, val display: String)

@Serializable
private data class CopyApiGroupDto(
    @SerialName("path_word") val pathWord: String,
    val name: String
)

@Serializable
private data class CopyApiChapterListDto(
    val list: List<CopyApiChapterDto> = emptyList(),
    val total: Int = 0
)

@Serializable
private data class CopyApiChapterDto(
    val uuid: String,
    val name: String,
    @SerialName("comic_path_word") val comicPathWord: String,
    @SerialName("datetime_created") val datetimeCreated: String? = null
) {
    fun toMangaChapter(
        group: CopyApiGroupDto,
        config: CopyApiNativeMangaSourceEngine.Config,
        order: Int
    ): MangaChapter {
        val url = config.chapterUrl(comicPathWord, uuid)
        val chapterTitle = if (group.pathWord == "default") name else "${group.name}：$name"
        return MangaChapter(
            title = chapterTitle,
            url = url,
            order = order,
            chapterNumber = Regex("""(?i)(?:第\s*)?(\d+(?:\.\d+)?)""")
                .find(name)?.groupValues?.getOrNull(1)?.toFloatOrNull(),
            uploadedAtEpochMs = parseUploadDate(datetimeCreated)
        )
    }
}

@Serializable
private data class CopyApiChapterResultDto(
    @SerialName("is_lock") val isLock: Boolean = false,
    val chapter: CopyApiChapterContentsDto
)

@Serializable
private data class CopyApiChapterContentsDto(val contents: List<CopyApiImageDto> = emptyList())

@Serializable
private data class CopyApiImageDto(val url: String)

private fun safePublicHttpsUrl(baseUrl: HttpUrl, raw: String): String {
    val url = runCatching { baseUrl.resolve(raw.trim()) }
        .getOrNull() ?: throw MangaSourceException("IMAGE_URL", "图片地址无效")
    val host = url.host.lowercase()
    require(url.isHttps && url.port == 443 && url.username.isEmpty() && url.password.isEmpty()) {
        "图片地址必须使用 HTTPS"
    }
    require(host.contains('.') && host != "localhost" && !host.endsWith(".local")) {
        "图片地址主机名无效"
    }
    require(!host.matches(Regex("""\d{1,3}(?:\.\d{1,3}){3}""")) && !host.contains(':')) {
        "图片地址不允许使用 IP 字面量"
    }
    return url.toString()
}

private fun parseUploadDate(raw: String?): Long? {
    val value = raw?.trim().orEmpty()
    if (value.isBlank()) return null
    return runCatching { OffsetDateTime.parse(value).toInstant().toEpochMilli() }.getOrNull()
        ?: runCatching { Instant.parse(value).toEpochMilli() }.getOrNull()
        ?: runCatching { LocalDateTime.parse(value.replace(' ', 'T')).toInstant(ZoneOffset.UTC).toEpochMilli() }.getOrNull()
        ?: runCatching { LocalDate.parse(value).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli() }.getOrNull()
}

private fun isSafePathWord(value: String): Boolean =
    value.matches(Regex("[A-Za-z0-9_-]{1,160}"))

