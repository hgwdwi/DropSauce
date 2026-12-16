package io.github.hgwdwi.tsubakireader.next.source

import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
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
    ): List<MangaSearchHit> = searchPage(source, request).hits

    override suspend fun searchPage(
        source: SourceDescriptor,
        request: MangaSearchRequest
    ): MangaSearchPage {
        require(request.keyword.isNotBlank()) { "搜索关键词不能为空" }
        require(request.page in 1..MAX_SEARCH_PAGES) { "搜索页码超出限制" }
        val config = MangaSourceConfig.parse(source)
        return loadListPage(
            source, config, config.search, request.keyword, request.page, "SEARCH", request.filters
        )
    }

    override suspend fun browsePage(
        source: SourceDescriptor,
        request: MangaBrowseRequest
    ): MangaSearchPage {
        require(request.mode != MangaDiscoveryMode.SEARCH) { "搜索模式必须使用 searchPage" }
        require(request.page in 1..MAX_SEARCH_PAGES) { "浏览页码超出限制" }
        val config = MangaSourceConfig.parse(source)
        val rules = when (request.mode) {
            MangaDiscoveryMode.POPULAR -> config.popular
            MangaDiscoveryMode.LATEST -> config.latest
            MangaDiscoveryMode.SEARCH -> null
        } ?: throw UnsupportedOperationException(
            if (request.mode == MangaDiscoveryMode.POPULAR) "该原生漫画来源未配置热门列表"
            else "该原生漫画来源未配置最新更新列表"
        )
        return loadListPage(
            source, config, rules, null, request.page, request.mode.name, applyFilters = false
        )
    }

    private suspend fun loadListPage(
        source: SourceDescriptor,
        config: MangaSourceConfig,
        rules: JsonObject,
        keyword: String?,
        page: Int,
        stage: String,
        filters: List<MangaSourceFilterValue> = emptyList(),
        applyFilters: Boolean = true
    ): MangaSearchPage {
        val url = config.expandUrl(rules.required("url"), keyword.orEmpty(), page, filters, applyFilters)
        val document = Jsoup.parse(transport.get(url, config.headers), url)
        val rows = document.select(rules.required("itemSelector"))
        require(rows.size <= MAX_SEARCH_RESULTS) {
            "$stage 列表超过 $MAX_SEARCH_RESULTS 条安全上限"
        }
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
                    detailUrl = config.resolveFrom(url, detailUrl),
                    coverUrl = rules.optional("cover")?.let { extract(row, it) }
                        ?.takeIf(String::isNotBlank)?.let { config.resolveFrom(url, it) },
                    latestChapter = rules.optional("latestChapter")
                        ?.let { extract(row, it).ifBlank { null } }
                )
            }
        }
        if (rows.isNotEmpty() && results.isEmpty()) {
            throw MangaSourceException(
                "${stage}_PARSE",
                "找到候选条目，但无法同时提取漫画名称和详情链接；请检查 itemSelector / title / detailUrl"
            )
        }
        val nextPageUrl = rules.optional("nextPageUrl")
            ?.let { extract(document, it).takeIf(String::isNotBlank) }
        nextPageUrl?.let { config.resolveFrom(url, it) }
        return MangaSearchPage(
            page = page,
            hits = results,
            hasNextPage = if (rules.optional("nextPageUrl") == null) null else nextPageUrl != null
        )
    }

    override suspend fun loadFilters(
        source: SourceDescriptor
    ): List<MangaSourceFilterDescriptor> =
        MangaSourceConfig.parse(source).filters.map { it.descriptor }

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
            ?.let { config.resolveFrom(absoluteUrl, it) }
            ?: absoluteUrl

        return MangaDetail(
            sourceId = source.id,
            title = title,
            description = rules.optional("description")?.let { extract(document, it).ifBlank { null } },
            coverUrl = rules.optional("cover")?.let { extract(document, it) }
                ?.takeIf(String::isNotBlank)?.let { config.resolveFrom(absoluteUrl, it) },
            chapterIndexUrl = chapterIndexUrl,
            author = rules.optional("author")?.let { extract(document, it).ifBlank { null } },
            artist = rules.optional("artist")?.let { extract(document, it).ifBlank { null } },
            genres = rules.optional("genres")?.let { extractAll(document, it) }.orEmpty(),
            status = rules.optional("status")?.let { extract(document, it).ifBlank { null } },
            alternativeTitles = rules.optional("alternativeTitles")
                ?.let { extractAll(document, it) }.orEmpty()
        )
    }

    override suspend fun loadChapters(
        source: SourceDescriptor,
        detail: MangaDetail
    ): List<MangaChapter> {
        val config = MangaSourceConfig.parse(source)
        val rules = config.chapters
        val itemSelector = rules.required("itemSelector")
        val titleRule = rules.required("title")
        val urlRule = rules.required("url")
        val chapterNumberRule = rules.optional("chapterNumber")
        val dateUploadRule = rules.optional("dateUpload")
        val scanlatorRule = rules.optional("scanlator")
        val lockedRule = rules.optional("locked")
        val nextPageRule = rules.optional("nextPageUrl")
        var currentUrl = config.resolve(detail.chapterIndexUrl)
        var pagesRead = 0
        val visitedPageUrls = HashSet<String>()
        val seenChapterUrls = HashSet<String>()
        val chapters = ArrayList<MangaChapter>()

        while (true) {
            require(pagesRead < MAX_HTML_PAGINATION_PAGES) {
                "CHAPTER_PAGINATION_LIMIT: 章节目录分页超过安全上限"
            }
            if (!visitedPageUrls.add(currentUrl)) {
                throw MangaSourceException("CHAPTER_PAGINATION", "章节目录分页链接形成循环")
            }

            val document = Jsoup.parse(transport.get(currentUrl, config.headers), currentUrl)
            val rows = document.select(itemSelector)
            require(rows.size <= MAX_CHAPTERS) {
                "CHAPTER_LIMIT: 单页章节节点数量超过安全上限"
            }
            val parsed = rows.mapNotNull { row ->
                val title = extract(row, titleRule)
                val rawUrl = extract(row, urlRule)
                if (title.isBlank() || rawUrl.isBlank()) {
                    null
                } else {
                    MangaChapter(
                        title = title,
                        url = config.resolveFrom(currentUrl, rawUrl),
                        order = -1,
                        chapterNumber = chapterNumberRule?.let { extract(row, it).toFloatOrNull() }
                            ?.takeIf { it.isFinite() && it > 0f },
                        uploadedAtEpochMs = dateUploadRule?.let { parseMangaTimestamp(extract(row, it)) },
                        scanlator = scanlatorRule?.let { extract(row, it).ifBlank { null } },
                        locked = lockedRule?.let { parseMangaLocked(extract(row, it)) } ?: false
                    )
                }
            }
            if (rows.isNotEmpty() && parsed.isEmpty()) {
                throw MangaSourceException(
                    "CHAPTER_PARSE",
                    "找到章节节点，但无法提取章节名称和链接；请检查 chapters.title / chapters.url"
                )
            }

            parsed.forEach { chapter ->
                if (seenChapterUrls.add(chapter.url)) {
                    require(chapters.size < MAX_CHAPTERS) {
                        "CHAPTER_LIMIT: 章节数量超过安全上限"
                    }
                    chapters += chapter.copy(order = chapters.size)
                }
            }

            pagesRead += 1
            val nextRaw = nextPageRule
                ?.let { extract(document, it).takeIf(String::isNotBlank) }
            if (nextRaw == null) break

            val nextUrl = config.resolveFrom(currentUrl, nextRaw)
            if (nextUrl in visitedPageUrls) {
                throw MangaSourceException("CHAPTER_PAGINATION", "章节目录分页链接形成循环")
            }
            currentUrl = nextUrl
        }
        return chapters
    }

    override suspend fun loadPages(
        source: SourceDescriptor,
        chapter: MangaChapter
    ): List<MangaPageRef> {
        val config = MangaSourceConfig.parse(source)
        val rules = config.pages
        val itemSelector = rules.required("itemSelector")
        val imageRule = rules.required("imageUrl")
        val refererRule = rules.optional("referer")
        val nextPageRule = rules.optional("nextPageUrl")
        var currentUrl = config.resolve(chapter.url)
        var pagesRead = 0
        val visitedPageUrls = HashSet<String>()
        // Preserve first-seen order and the HTML page that must be sent as each image's referer.
        val imageRefs = linkedMapOf<String, String>()

        while (true) {
            require(pagesRead < MAX_HTML_PAGINATION_PAGES) {
                "IMAGE_PAGINATION_LIMIT: 图片列表分页超过安全上限"
            }
            if (!visitedPageUrls.add(currentUrl)) {
                throw MangaSourceException("IMAGE_PAGINATION", "图片列表分页链接形成循环")
            }

            val document = Jsoup.parse(transport.get(currentUrl, config.headers), currentUrl)
            val nodes = document.select(itemSelector)
            require(nodes.size <= MAX_PAGES) {
                "IMAGE_LIMIT: 单页图片节点数量超过安全上限"
            }
            val referer = refererRule
                ?.let { extract(document, it).takeIf(String::isNotBlank) }
                ?.let { config.resolveFrom(currentUrl, it) }
                ?: currentUrl
            nodes.forEach { node ->
                val rawImageUrl = extract(node, imageRule)
                if (rawImageUrl.isNotBlank()) {
                    val imageUrl = config.resolveFrom(currentUrl, rawImageUrl)
                    if (!imageRefs.containsKey(imageUrl)) {
                        require(imageRefs.size < MAX_PAGES) {
                            "IMAGE_LIMIT: 单章图片数量超过安全上限"
                        }
                        imageRefs[imageUrl] = referer
                    }
                }
            }

            pagesRead += 1
            val nextRaw = nextPageRule
                ?.let { extract(document, it).takeIf(String::isNotBlank) }
            if (nextRaw == null) break

            val nextUrl = config.resolveFrom(currentUrl, nextRaw)
            if (nextUrl in visitedPageUrls) {
                throw MangaSourceException("IMAGE_PAGINATION", "图片列表分页链接形成循环")
            }
            currentUrl = nextUrl
        }

        require(imageRefs.isNotEmpty()) {
            "IMAGE_PARSE: 当前章节没有提取到图片；请检查 pages.itemSelector / pages.imageUrl"
        }
        return imageRefs.entries.mapIndexed { index, (imageUrl, referer) ->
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

    private fun extractAll(root: Element, rawRule: String): List<String> {
        val rule = rawRule.trim()
        require(rule.isNotBlank()) { "漫画 CSS 列表规则不能为空" }
        require(
            !rule.contains("@js:", ignoreCase = true) &&
                !rule.contains("<js>", ignoreCase = true) &&
                !rule.contains("javascript:", ignoreCase = true)
        ) { "UNSUPPORTED_RULE: 漫画来源不执行 JavaScript 规则" }
        val split = rule.lastIndexOf('@')
        val selector = if (split >= 0) rule.substring(0, split).trim() else rule
        val property = if (split >= 0) rule.substring(split + 1).trim() else "text"
        val targets = if (selector.isBlank()) listOf(root) else root.select(selector).toList()
        return targets.flatMap { target ->
            extract(target, "@$property").split(Regex("[,，、|;；\\\\n]+"))
        }.map(String::trim).filter(String::isNotBlank).distinct()
    }

    private companion object {
        const val MAX_SEARCH_PAGES = 200
        const val MAX_SEARCH_RESULTS = 100
        const val MAX_CHAPTERS = 2_000
        const val MAX_PAGES = 500
        const val MAX_HTML_PAGINATION_PAGES = 100
        const val MAX_IMAGE_BYTES = 20 * 1024 * 1024
    }
}

private fun parseMangaTimestamp(raw: String): Long? {
    val value = raw.trim()
    val numeric = value.toLongOrNull()
    if (numeric != null) {
        if (numeric <= 0L) return null
        return if (numeric < 100_000_000_000L) numeric * 1000L else numeric
    }
    return runCatching { Instant.parse(value).toEpochMilli() }.getOrNull()
        ?: runCatching { OffsetDateTime.parse(value).toInstant().toEpochMilli() }.getOrNull()
        ?: runCatching { LocalDateTime.parse(value.replace(' ', 'T')).toInstant(ZoneOffset.UTC).toEpochMilli() }.getOrNull()
        ?: runCatching { LocalDate.parse(value).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli() }.getOrNull()
}

private fun parseMangaLocked(raw: String): Boolean =
    raw.trim().lowercase() in setOf("1", "true", "yes", "locked", "lock", "锁定", "已锁定")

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
        suspendCancellableCoroutine { continuation ->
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
            val call = client.newCall(request)
            // Cancel the actual socket/response read, not just the awaiting
            // coroutine. An old restore must release the metadata request slot.
            continuation.invokeOnCancellation { call.cancel() }
            if (!continuation.isActive) return@suspendCancellableCoroutine
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    continuation.resumeWith(Result.failure(e))
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = try {
                        Result.success(response.use {
                            if (!it.isSuccessful) {
                                throw MangaSourceException(
                                    "HTTP", "HTTP " + it.code + "：" + it.request.url.host
                                )
                            }
                            it.body.string()
                        })
                    } catch (error: Exception) {
                        Result.failure(error)
                    }
                    // The response is always closed, including a late callback
                    // after coroutine cancellation. Never hand a live body to UI.
                    continuation.resumeWith(result)
                }
            })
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

private const val MAX_NATIVE_FILTERS = 64
private const val MAX_FILTER_TEXT_LENGTH = 200

private data class MangaCssFilterOption(
    val label: String,
    val value: String
)

private data class MangaCssFilterRule(
    val descriptor: MangaSourceFilterDescriptor,
    val param: String?,
    val directionParam: String?,
    val optionValues: List<String>,
    val valueSeparator: String = ",",
    val checkedValue: String = "1",
    val uncheckedValue: String = "",
    val ascendingValue: String = "asc",
    val descendingValue: String = "desc"
)

private data class MangaSourceConfig(
    val baseUrl: String,
    val headers: Map<String, String>,
    val search: JsonObject,
    val filters: List<MangaCssFilterRule>,
    val popular: JsonObject?,
    val latest: JsonObject?,
    val detail: JsonObject,
    val chapters: JsonObject,
    val pages: JsonObject
) {
    fun expandUrl(
        template: String,
        keyword: String,
        page: Int,
        selectedFilters: List<MangaSourceFilterValue> = emptyList(),
        applyFilters: Boolean = true
    ): String {
        require(
            !template.contains("@js:", ignoreCase = true) &&
                !template.contains("<js>", ignoreCase = true) &&
                !template.contains("@post:", ignoreCase = true)
        ) { "UNSUPPORTED_RULE: 漫画来源只支持 HTTP GET 模板，不执行脚本或 POST" }
        require(selectedFilters.map { it.index }.distinct().size == selectedFilters.size) {
            "原生漫画筛选条件包含重复索引"
        }
        val selectedByIndex = selectedFilters.associate { it.index to it.value }
        require(selectedByIndex.keys.all { index -> index in filters.indices }) {
            "原生漫画筛选条件索引无效，请重新打开筛选面板"
        }

        val parameters = ArrayList<Pair<String, String>>()
        fun addParameter(name: String?, value: String) {
            if (name != null && value.isNotEmpty()) parameters += name to value
        }

        if (applyFilters) {
            filters.forEach { rule ->
                val raw = selectedByIndex[rule.descriptor.index] ?: rule.descriptor.initialValue
                when (rule.descriptor.kind) {
                MangaSourceFilterKind.SELECT,
                MangaSourceFilterKind.TRISTATE -> {
                    val index = raw.toIntOrNull()
                        ?: throw IllegalArgumentException("筛选项 " + rule.descriptor.name + " 的选项索引无效")
                    val value = rule.optionValues.getOrNull(index)
                        ?: throw IllegalArgumentException("筛选项 " + rule.descriptor.name + " 的选项超出范围")
                    addParameter(rule.param, value)
                }
                MangaSourceFilterKind.MULTI_SELECT -> {
                    val indexes = if (raw.isBlank()) emptyList() else raw.split(',').map { token ->
                        token.trim().toIntOrNull()
                            ?: throw IllegalArgumentException("多选项 " + rule.descriptor.name + " 的索引无效")
                    }
                    require(indexes.distinct().size == indexes.size) {
                        "多选项 " + rule.descriptor.name + " 包含重复选项"
                    }
                    val values = indexes.map { index ->
                        rule.optionValues.getOrNull(index)
                            ?: throw IllegalArgumentException("多选项 " + rule.descriptor.name + " 的选项超出范围")
                    }
                    addParameter(rule.param, values.joinToString(rule.valueSeparator))
                }
                MangaSourceFilterKind.TEXT -> {
                    val value = raw.trim()
                    require(value.length <= MAX_FILTER_TEXT_LENGTH) {
                        "筛选项 " + rule.descriptor.name + " 的文本超过 " +
                            MAX_FILTER_TEXT_LENGTH + " 个字符"
                    }
                    addParameter(rule.param, value)
                }
                MangaSourceFilterKind.CHECKBOX -> {
                    val checked = raw.toBooleanStrictOrNull()
                        ?: throw IllegalArgumentException("筛选项 " + rule.descriptor.name + " 的布尔值无效")
                    addParameter(rule.param, if (checked) rule.checkedValue else rule.uncheckedValue)
                }
                MangaSourceFilterKind.SORT -> {
                    val parts = raw.split('|', limit = 2)
                    val index = parts.firstOrNull()?.toIntOrNull()
                        ?: throw IllegalArgumentException("排序项 " + rule.descriptor.name + " 的选项索引无效")
                    val ascending = parts.getOrNull(1)?.toBooleanStrictOrNull()
                        ?: throw IllegalArgumentException("排序项 " + rule.descriptor.name + " 的方向无效")
                    val value = rule.optionValues.getOrNull(index)
                        ?: throw IllegalArgumentException("排序项 " + rule.descriptor.name + " 的选项超出范围")
                    addParameter(rule.param, value)
                    addParameter(
                        rule.directionParam,
                        if (ascending) rule.ascendingValue else rule.descendingValue
                    )
                }
                MangaSourceFilterKind.HEADER,
                MangaSourceFilterKind.SEPARATOR -> Unit
                MangaSourceFilterKind.UNSUPPORTED -> {
                    require(raw.isBlank()) {
                        "筛选项 " + rule.descriptor.name + " 的类型暂不支持"
                    }
                }
                }
            }
        }

        val encodedKeyword = URLEncoder.encode(keyword, StandardCharsets.UTF_8.name())
        val expanded = template
            .replace("{{keyword}}", encodedKeyword, ignoreCase = true)
            .replace("{{page}}", page.toString(), ignoreCase = true)
            .replace("{{baseUrl}}", baseUrl, ignoreCase = true)
        val withFilters = appendQueryParameters(expanded, parameters)
        return resolve(withFilters)
    }

    private fun appendQueryParameters(
        url: String,
        parameters: List<Pair<String, String>>
    ): String {
        if (parameters.isEmpty()) return url
        val base = url.substringBefore('#')
        val separator = when {
            '?' !in base -> "?"
            base.endsWith('?') || base.endsWith('&') -> ""
            else -> "&"
        }
        val query = parameters.joinToString("&") { (name, value) ->
            URLEncoder.encode(name, StandardCharsets.UTF_8.name()) + "=" +
                URLEncoder.encode(value, StandardCharsets.UTF_8.name())
        }
        return base + separator + query
    }

    fun resolve(value: String): String = resolveFrom(baseUrl, value)

    /** Resolve relative links against the HTML page that actually declared them. */
    fun resolveFrom(referenceUrl: String, value: String): String {
        require(value.isNotBlank()) { "漫画来源 URL 不能为空" }
        return runCatching {
            val resolved = URI(referenceUrl).resolve(value.trim())
            require(
                (resolved.scheme.equals("http", true) || resolved.scheme.equals("https", true)) &&
                    !resolved.host.isNullOrBlank() &&
                    resolved.rawUserInfo == null
            ) { "仅允许不含用户信息的 HTTP(S) 漫画来源链接" }
            // URL fragments are client-side only; strip them so they cannot bypass page-loop checks.
            resolved.toString().substringBefore('#')
        }.getOrElse {
            throw MangaSourceException("URL", "无法解析或不允许的漫画来源链接")
        }
    }

    companion object {
        private fun parseFilters(element: JsonElement?): List<MangaCssFilterRule> {
            if (element == null) return emptyList()
            val array = element as? JsonArray
                ?: throw MangaSourceException("CONFIG", "filters 必须是 JSON 数组")
            require(array.size <= MAX_NATIVE_FILTERS) {
                "CONFIG: 漫画筛选条件超过 " + MAX_NATIVE_FILTERS + " 项"
            }
            val usedParameters = HashSet<String>()
            return array.mapIndexed { index, value ->
                val obj = value as? JsonObject
                    ?: throw MangaSourceException("CONFIG", "第 " + (index + 1) + " 个筛选条件必须是 JSON 对象")
                val id = obj.string("id").ifBlank { "filter_$index" }
                require(id.matches(Regex("[A-Za-z][A-Za-z0-9_-]{0,63}"))) {
                    "CONFIG: 筛选条件 id 格式无效"
                }
                val name = obj.string("name").ifBlank { id }
                val type = obj.string("type").lowercase()
                val kind = when (type) {
                    "header" -> MangaSourceFilterKind.HEADER
                    "separator" -> MangaSourceFilterKind.SEPARATOR
                    "select" -> MangaSourceFilterKind.SELECT
                    "multi_select", "tags" -> MangaSourceFilterKind.MULTI_SELECT
                    "text" -> MangaSourceFilterKind.TEXT
                    "checkbox" -> MangaSourceFilterKind.CHECKBOX
                    "tristate" -> MangaSourceFilterKind.TRISTATE
                    "sort" -> MangaSourceFilterKind.SORT
                    else -> MangaSourceFilterKind.UNSUPPORTED
                }
                val options = (obj["options"] as? JsonArray)?.map { option ->
                    when (option) {
                        is JsonPrimitive -> {
                            val text = option.contentOrNull.orEmpty()
                            MangaCssFilterOption(text, text)
                        }
                        is JsonObject -> {
                            val label = option.string("label")
                            val optionValue = option.string("value")
                            require(label.isNotBlank()) { "CONFIG: 筛选项 " + name + " 存在空选项名称" }
                            MangaCssFilterOption(label, optionValue)
                        }
                        else -> throw MangaSourceException("CONFIG", "筛选项 " + name + " 的 options 格式无效")
                    }
                }.orEmpty()

                fun parameter(key: String, required: Boolean): String? {
                    val raw = obj.string(key).trim()
                    if (raw.isEmpty()) {
                        require(!required) { "CONFIG: 筛选项 " + name + " 缺少 " + key }
                        return null
                    }
                    require(raw.matches(Regex("[A-Za-z][A-Za-z0-9_.-]{0,63}"))) {
                        "CONFIG: 筛选项 " + name + " 的 " + key + " 格式无效"
                    }
                    require(usedParameters.add(raw)) {
                        "CONFIG: 筛选项 " + name + " 的查询参数 " + raw + " 重复"
                    }
                    return raw
                }

                val param = when (kind) {
                    MangaSourceFilterKind.SELECT,
                    MangaSourceFilterKind.MULTI_SELECT,
                    MangaSourceFilterKind.TEXT,
                    MangaSourceFilterKind.CHECKBOX,
                    MangaSourceFilterKind.TRISTATE,
                    MangaSourceFilterKind.SORT -> parameter("param", true)
                    else -> null
                }
                val directionParam = if (kind == MangaSourceFilterKind.SORT) {
                    parameter("directionParam", true)
                } else {
                    null
                }

                if (kind in setOf(
                        MangaSourceFilterKind.SELECT,
                        MangaSourceFilterKind.MULTI_SELECT,
                        MangaSourceFilterKind.TRISTATE,
                        MangaSourceFilterKind.SORT
                    )
                ) {
                    require(options.isNotEmpty()) { "CONFIG: 筛选项 " + name + " 缺少 options" }
                }
                if (kind == MangaSourceFilterKind.TRISTATE) {
                    require(options.size == 3) {
                        "CONFIG: 三态筛选项 " + name + " 必须恰好提供三个选项"
                    }
                }

                val defaultIndex = obj.string("defaultIndex").ifBlank { "0" }.toIntOrNull()
                    ?: throw MangaSourceException("CONFIG", "筛选项 " + name + " 的 defaultIndex 无效")
                if (kind in setOf(
                        MangaSourceFilterKind.SELECT,
                        MangaSourceFilterKind.TRISTATE,
                        MangaSourceFilterKind.SORT
                    )
                ) {
                    require(defaultIndex in options.indices) {
                        "CONFIG: 筛选项 " + name + " 的 defaultIndex 超出 options 范围"
                    }
                }

                val initialValue = when (kind) {
                    MangaSourceFilterKind.SELECT,
                    MangaSourceFilterKind.TRISTATE -> defaultIndex.toString()
                    MangaSourceFilterKind.MULTI_SELECT -> {
                        val rawDefaults = obj.string("defaultIndices").trim()
                        val indexes = if (rawDefaults.isBlank()) emptyList() else rawDefaults.split(',').map { token ->
                            token.trim().toIntOrNull()
                                ?: throw MangaSourceException("CONFIG", "筛选项 " + name + " 的 defaultIndices 无效")
                        }
                        require(indexes.distinct().size == indexes.size && indexes.all { it in options.indices }) {
                            "CONFIG: 筛选项 " + name + " 的 defaultIndices 超出范围或包含重复项"
                        }
                        indexes.joinToString(",")
                    }
                    MangaSourceFilterKind.TEXT -> obj.string("default").also {
                        require(it.length <= MAX_FILTER_TEXT_LENGTH) {
                            "CONFIG: 筛选项 " + name + " 的默认文本过长"
                        }
                    }
                    MangaSourceFilterKind.CHECKBOX ->
                        (obj.string("default").toBooleanStrictOrNull() ?: false).toString()
                    MangaSourceFilterKind.SORT -> {
                        val ascending = obj.string("ascending").toBooleanStrictOrNull() ?: true
                        "$defaultIndex|$ascending"
                    }
                    else -> ""
                }
                val valueSeparator = obj.string("separator").ifBlank { "," }
                if (kind == MangaSourceFilterKind.MULTI_SELECT) {
                    require(valueSeparator.length in 1..8) {
                        "CONFIG: 多选筛选项 " + name + " 的 separator 长度无效"
                    }
                }
                val checkedValue = obj.string("checkedValue").ifBlank { "1" }
                val uncheckedValue = obj.string("uncheckedValue")
                val ascendingValue = obj.string("ascendingValue").ifBlank { "asc" }
                val descendingValue = obj.string("descendingValue").ifBlank { "desc" }

                MangaCssFilterRule(
                    descriptor = MangaSourceFilterDescriptor(
                        index = index,
                        name = name,
                        kind = kind,
                        options = options.map { it.label },
                        initialValue = initialValue
                    ),
                    param = param,
                    directionParam = directionParam,
                    optionValues = options.map { it.value },
                    valueSeparator = valueSeparator,
                    checkedValue = checkedValue,
                    uncheckedValue = uncheckedValue,
                    ascendingValue = ascendingValue,
                    descendingValue = descendingValue
                )
            }
        }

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
                filters = parseFilters(root["filters"]),
                popular = root.optionalObjectValue("popular"),
                latest = root.optionalObjectValue("latest"),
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

private fun JsonObject.optionalObjectValue(key: String): JsonObject? {
    val value = this[key] ?: return null
    return value as? JsonObject
        ?: throw MangaSourceException("CONFIG", "$key 必须是 JSON 对象")
}

private fun JsonObject.required(key: String): String =
    string(key).also { require(it.isNotBlank()) { "CONFIG: 缺少 $key" } }

private fun JsonObject.optional(key: String): String? =
    string(key).takeIf(String::isNotBlank)
