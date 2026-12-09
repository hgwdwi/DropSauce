package io.github.hgwdwi.tsubakireader.next.source

import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Element

/**
 * Native manga source engine.
 *
 * Its JSON schema is intentionally independent from Legado. It supports bounded HTTP GET +
 * CSS selectors only; imported scripts are data and are never evaluated.
 */
class MangaCssSourceEngine(
    private val transport: MangaHtmlTransport = OkHttpMangaHtmlTransport(),
    private val imageTransport: MangaImageTransport = OkHttpMangaImageTransport()
) : MangaSourceEngine {

    override val engineId: String = "manga-native-css-v1"

    override suspend fun test(source: SourceDescriptor): SourceTestReport {
        val now = System.currentTimeMillis()
        return runCatching {
            val config = MangaSourceConfig.parse(source)
            val html = transport.get(config.baseUrl, config.headers)
            require(html.isNotBlank()) { "来源首页返回空内容" }
            SourceTestReport(
                sourceId = source.id,
                family = SourceFamily.MANGA,
                verification = SourceVerification.CONNECTIVITY_PASSED,
                stage = "BASE_URL",
                checkedAtEpochMs = now,
                safeMessage = "漫画来源首页连通；尚未验证搜索、章节和图片"
            )
        }.getOrElse { error ->
            SourceTestReport(
                sourceId = source.id,
                family = SourceFamily.MANGA,
                verification = SourceVerification.FAILED,
                stage = "BASE_URL",
                checkedAtEpochMs = now,
                safeMessage = error.message ?: "连接失败"
            )
        }
    }

    override suspend fun search(
        source: SourceDescriptor,
        request: MangaSearchRequest
    ): List<MangaSearchHit> {
        require(request.keyword.isNotBlank()) { "搜索关键词不能为空" }
        require(request.page in 1..MAX_SEARCH_PAGES) { "搜索页码超出限制" }

        val config = MangaSourceConfig.parse(source)
        val rules = config.search
        val url = config.expandUrl(rules.required("url"), request.keyword, request.page)
        val document = Jsoup.parse(transport.get(url, config.headers), url)
        val rows = document.select(rules.required("itemSelector")).take(MAX_SEARCH_RESULTS)

        val results = rows.mapNotNull { row ->
            val title = extract(row, rules.required("title"))
            val detailUrl = extract(row, rules.required("detailUrl"))
            if (title.isBlank() || detailUrl.isBlank()) {
                null
            } else {
                MangaSearchHit(
                    sourceId = source.id,
                    title = title,
                    author = rules.optional("author")?.let { extract(row, it).ifBlank { null } },
                    detailUrl = config.resolve(detailUrl),
                    coverUrl = rules.optional("cover")?.let { extract(row, it) }
                        ?.takeIf(String::isNotBlank)?.let(config::resolve),
                    latestChapter = rules.optional("latestChapter")
                        ?.let { extract(row, it).ifBlank { null } }
                )
            }
        }

        if (rows.isNotEmpty() && results.isEmpty()) {
            throw MangaSourceException(
                "SEARCH_PARSE",
                "找到候选条目，但无法同时提取漫画名称和详情链接；请检查 search.title / search.detailUrl"
            )
        }
        return results
    }

    override suspend fun loadDetail(
        source: SourceDescriptor,
        detailUrl: String
    ): MangaDetail {
        val config = MangaSourceConfig.parse(source)
        val absoluteUrl = config.resolve(detailUrl)
        val document = Jsoup.parse(transport.get(absoluteUrl, config.headers), absoluteUrl)
        val rules = config.detail

        val title = rules.optional("title")?.let { extract(document, it) }
            ?.ifBlank { null }
            ?: document.selectFirst("h1")?.text().orEmpty()
        require(title.isNotBlank()) {
            "DETAIL_PARSE: 无法提取漫画名称；请检查 detail.title"
        }

        val chapterIndexUrl = rules.optional("chapterListUrl")
            ?.let { extract(document, it).takeIf(String::isNotBlank) }
            ?.let(config::resolve)
            ?: absoluteUrl

        return MangaDetail(
            sourceId = source.id,
            title = title,
            description = rules.optional("description")?.let { extract(document, it).ifBlank { null } },
            coverUrl = rules.optional("cover")?.let { extract(document, it) }
                ?.takeIf(String::isNotBlank)?.let(config::resolve),
            chapterIndexUrl = chapterIndexUrl
        )
    }

    override suspend fun loadChapters(
        source: SourceDescriptor,
        detail: MangaDetail
    ): List<MangaChapter> {
        val config = MangaSourceConfig.parse(source)
        val document = Jsoup.parse(
            transport.get(config.resolve(detail.chapterIndexUrl), config.headers),
            detail.chapterIndexUrl
        )
        val rules = config.chapters
        val rows = document.select(rules.required("itemSelector")).take(MAX_CHAPTERS)
        val chapters = rows.mapIndexedNotNull { index, row ->
            val title = extract(row, rules.required("title"))
            val url = extract(row, rules.required("url"))
            if (title.isBlank() || url.isBlank()) null
            else MangaChapter(title = title, url = config.resolve(url), order = index)
        }
        if (rows.isNotEmpty() && chapters.isEmpty()) {
            throw MangaSourceException(
                "CHAPTER_PARSE",
                "找到章节节点，但无法提取章节名称和链接；请检查 chapters.title / chapters.url"
            )
        }
        return chapters
    }

    override suspend fun loadPages(
        source: SourceDescriptor,
        chapter: MangaChapter
    ): List<MangaPageRef> {
        val config = MangaSourceConfig.parse(source)
        val chapterUrl = config.resolve(chapter.url)
        val document = Jsoup.parse(transport.get(chapterUrl, config.headers), chapterUrl)
        val rules = config.pages
        val nodes = document.select(rules.required("itemSelector")).take(MAX_PAGES)
        val images = nodes.mapNotNull { node ->
            extract(node, rules.required("imageUrl"))
                .takeIf(String::isNotBlank)
                ?.let(config::resolve)
        }.distinct()

        require(images.isNotEmpty()) {
            "IMAGE_PARSE: 当前章节没有提取到图片；请检查 pages.itemSelector / pages.imageUrl"
        }
        val referer = rules.optional("referer")
            ?.let { extract(document, it).takeIf(String::isNotBlank) }
            ?.let(config::resolve)
            ?: chapterUrl
        return images.mapIndexed { index, imageUrl ->
            MangaPageRef(pageNumber = index, imageUrl = imageUrl, referer = referer)
        }
    }

    override suspend fun fetchImage(source: SourceDescriptor, page: MangaPageRef): ByteArray {
        val config = MangaSourceConfig.parse(source)
        val headers = config.headers.toMutableMap()
        page.referer?.takeIf(String::isNotBlank)?.let { headers["Referer"] = it }
        val bytes = imageTransport.get(page.imageUrl, headers)
        require(bytes.isNotEmpty()) { "IMAGE_DOWNLOAD: 图片响应为空" }
        require(bytes.size <= MAX_IMAGE_BYTES) { "IMAGE_DOWNLOAD: 图片超过 20 MiB 限制" }
        require(isRecognizedImage(bytes)) { "IMAGE_DECODE: 响应内容不是受支持的图片格式" }
        return bytes
    }

    private fun isRecognizedImage(bytes: ByteArray): Boolean {
        fun u(index: Int) = bytes[index].toInt() and 0xff
        if (bytes.size >= 3 && u(0) == 0xff && u(1) == 0xd8 && u(2) == 0xff) return true
        if (bytes.size >= 8 &&
            u(0) == 0x89 && u(1) == 0x50 && u(2) == 0x4e && u(3) == 0x47 &&
            u(4) == 0x0d && u(5) == 0x0a && u(6) == 0x1a && u(7) == 0x0a
        ) return true
        if (bytes.size >= 6) {
            val header = bytes.copyOfRange(0, 6).decodeToString()
            if (header == "GIF87a" || header == "GIF89a") return true
        }
        if (bytes.size >= 12) {
            val riff = bytes.copyOfRange(0, 4).decodeToString()
            val webp = bytes.copyOfRange(8, 12).decodeToString()
            if (riff == "RIFF" && webp == "WEBP") return true
        }
        return false
    }

    private fun extract(root: Element, rawRule: String): String {
        val rule = rawRule.trim()
        require(rule.isNotBlank()) { "漫画 CSS 规则不能为空" }
        if (
            rule.contains("@js:", ignoreCase = true) ||
            rule.contains("<js>", ignoreCase = true) ||
            rule.contains("javascript:", ignoreCase = true)
        ) {
            throw MangaSourceException("UNSUPPORTED_RULE", "漫画来源不执行 JavaScript 规则")
        }

        val split = rule.lastIndexOf('@')
        val selector = if (split >= 0) rule.substring(0, split).trim() else rule
        val property = if (split >= 0) rule.substring(split + 1).trim() else "text"
        val target = if (selector.isBlank()) root else root.selectFirst(selector) ?: return ""
        return when (property.lowercase()) {
            "", "text" -> target.text()
            "owntext" -> target.ownText()
            "html" -> target.html()
            "href" -> target.absUrl("href").ifBlank { target.attr("href") }
            "src" -> target.absUrl("src").ifBlank { target.attr("src") }
            else -> target.attr(property)
        }.trim()
    }

    private companion object {
        const val MAX_SEARCH_PAGES = 200
        const val MAX_SEARCH_RESULTS = 100
        const val MAX_CHAPTERS = 2_000
        const val MAX_PAGES = 500
        const val MAX_IMAGE_BYTES = 20 * 1024 * 1024
    }
}

interface MangaHtmlTransport {
    suspend fun get(url: String, headers: Map<String, String>): String
}

class OkHttpMangaHtmlTransport(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
) : MangaHtmlTransport {

    override suspend fun get(url: String, headers: Map<String, String>): String =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(url)
                .apply {
                    headers.forEach { (name, value) ->
                        if (name.isNotBlank() && value.isNotBlank()) header(name, value)
                    }
                    if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
                        header("User-Agent", DEFAULT_USER_AGENT)
                    }
                }
                .get()
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw MangaSourceException(
                        "HTTP",
                        "HTTP " + response.code + "：" + response.request.url.host
                    )
                }
                response.body.string()
            }
        }

    private companion object {
        const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36"
    }
}

class MangaSourceException(
    val stage: String,
    message: String
) : IllegalStateException(stage + ": " + message)


interface MangaImageTransport {
    suspend fun get(url: String, headers: Map<String, String>): ByteArray
}

class OkHttpMangaImageTransport(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
) : MangaImageTransport {

    override suspend fun get(url: String, headers: Map<String, String>): ByteArray =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(url)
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
                if (!response.isSuccessful) {
                    throw MangaSourceException(
                        "IMAGE_HTTP",
                        "图片 HTTP " + response.code + "：" + response.request.url.host
                    )
                }
                val body = response.body
                require(body.contentLength() <= MAX_IMAGE_BYTES) {
                    "IMAGE_DOWNLOAD: 图片超过 20 MiB 限制"
                }
                val output = java.io.ByteArrayOutputStream()
                body.byteStream().use { input ->
                    val buffer = ByteArray(8 * 1024)
                    var total = 0
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        require(total <= MAX_IMAGE_BYTES) {
                            "IMAGE_DOWNLOAD: 图片超过 20 MiB 限制"
                        }
                        output.write(buffer, 0, read)
                    }
                }
                output.toByteArray()
            }
        }

    private companion object {
        const val MAX_IMAGE_BYTES = 20L * 1024L * 1024L
    }
}

private data class MangaSourceConfig(
    val baseUrl: String,
    val headers: Map<String, String>,
    val search: JsonObject,
    val detail: JsonObject,
    val chapters: JsonObject,
    val pages: JsonObject
) {
    fun expandUrl(template: String, keyword: String, page: Int): String {
        require(
            !template.contains("@js:", ignoreCase = true) &&
                !template.contains("<js>", ignoreCase = true) &&
                !template.contains("@post:", ignoreCase = true)
        ) { "UNSUPPORTED_RULE: 漫画来源只支持 HTTP GET 模板，不执行脚本或 POST" }
        val encoded = URLEncoder.encode(keyword, StandardCharsets.UTF_8.name())
        return resolve(
            template
                .replace("{{keyword}}", encoded, ignoreCase = true)
                .replace("{{page}}", page.toString(), ignoreCase = true)
                .replace("{{baseUrl}}", baseUrl, ignoreCase = true)
        )
    }

    fun resolve(value: String): String {
        require(value.isNotBlank()) { "漫画来源 URL 不能为空" }
        return runCatching {
            val resolved = URI(baseUrl).resolve(value.trim())
            require(
                (resolved.scheme.equals("http", true) || resolved.scheme.equals("https", true)) &&
                    !resolved.host.isNullOrBlank()
            ) { "仅允许 HTTP(S) 漫画来源链接" }
            resolved.toString()
        }.getOrElse {
            throw MangaSourceException("URL", "无法解析或不允许的漫画来源链接")
        }
    }

    companion object {
        fun parse(source: SourceDescriptor): MangaSourceConfig {
            val root = runCatching {
                Json.parseToJsonElement(source.rawConfiguration) as? JsonObject
                    ?: throw IllegalArgumentException("漫画来源配置必须是 JSON 对象")
            }.getOrElse {
                throw MangaSourceException("CONFIG", "漫画来源 JSON 无法解析")
            }
            require(root.string("schema") == "tsubaki-manga-source") {
                "CONFIG: 不是椿阅原生漫画来源配置；不会按 Legado 规则解析"
            }
            require(root.string("schemaVersion") == "1") {
                "CONFIG: 不支持的漫画来源 schemaVersion"
            }
            val baseUrl = root.string("baseUrl").ifBlank { source.baseUrl }
            require(
                runCatching {
                    val uri = URI(baseUrl)
                    (uri.scheme == "https" || uri.scheme == "http") && !uri.host.isNullOrBlank()
                }.getOrDefault(false)
            ) { "CONFIG: baseUrl 必须是 HTTP(S) 地址" }

            val headers = (root["headers"] as? JsonObject)?.mapNotNull { (key, value) ->
                val text = (value as? JsonPrimitive)?.contentOrNull
                if (key.isBlank() || text.isNullOrBlank()) null else key to text
            }?.toMap().orEmpty()

            return MangaSourceConfig(
                baseUrl = baseUrl,
                headers = headers,
                search = root.objectValue("search"),
                detail = root.objectValue("detail"),
                chapters = root.objectValue("chapters"),
                pages = root.objectValue("pages")
            )
        }
    }
}

private fun JsonObject.string(key: String): String =
    (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

private fun JsonObject.objectValue(key: String): JsonObject =
    this[key] as? JsonObject ?: throw MangaSourceException("CONFIG", "缺少 $key 配置对象")

private fun JsonObject.required(key: String): String =
    string(key).also { require(it.isNotBlank()) { "CONFIG: 缺少 $key" } }

private fun JsonObject.optional(key: String): String? =
    string(key).takeIf(String::isNotBlank)
