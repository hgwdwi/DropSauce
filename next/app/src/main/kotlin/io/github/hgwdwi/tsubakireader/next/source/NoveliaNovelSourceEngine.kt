package io.github.hgwdwi.tsubakireader.next.source

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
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
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

fun interface NoveliaApiTransport {
    suspend fun get(url: String): String
}

/** Public JSON API transport. It is HTTPS-only, host-pinned, bounded and rate-limited. */
class OkHttpNoveliaApiTransport(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(18, TimeUnit.SECONDS)
        .callTimeout(22, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build(),
    private val minimumIntervalMs: Long = 350L
) : NoveliaApiTransport {
    private val requestMutex = Mutex()
    private var lastRequestStartedAt = 0L

    override suspend fun get(url: String): String = requestMutex.withLock {
        val parsed = url.toHttpUrlOrNull()
            ?: throw IllegalArgumentException("Novelia API URL 无效")
        require(parsed.isHttps && parsed.host == NoveliaNovelSourceEngine.HOST &&
            parsed.username.isEmpty() && parsed.password.isEmpty()) {
            "Novelia API 仅允许访问固定 HTTPS 主机"
        }
        val waitMs = minimumIntervalMs - (System.currentTimeMillis() - lastRequestStartedAt)
        if (waitMs > 0) delay(waitMs)
        lastRequestStartedAt = System.currentTimeMillis()

        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(parsed)
                .header("Accept", "application/json")
                .header("Referer", NoveliaNovelSourceEngine.BASE_URL + "/")
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 16) TsubakiReaderNext/0.6.1")
                .header("Cache-Control", "no-cache")
                .get()
                .build()
            client.newCall(request).execute().use { response ->
                if (response.code == 429) {
                    throw IllegalStateException("Novelia 请求频率受限（HTTP 429）；请稍后再试")
                }
                if (response.code == 401) {
                    throw IllegalStateException(
                        "Novelia API 拒绝访问（HTTP 401）；请检查站点登录状态或账号权限"
                    )
                }
                require(response.isSuccessful) {
                    "Novelia API HTTP " + response.code
                }
                val body = response.body ?: error("Novelia API 响应为空")
                require(body.contentLength() < 0L || body.contentLength() <= MAX_RESPONSE_BYTES.toLong()) {
                    "Novelia API 响应超过 8 MiB 限制"
                }
                val output = ByteArrayOutputStream()
                body.byteStream().use { input ->
                    val buffer = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= MAX_RESPONSE_BYTES) {
                            "Novelia API 响应超过 8 MiB 限制"
                        }
                        output.write(buffer, 0, count)
                    }
                }
                String(output.toByteArray(), StandardCharsets.UTF_8)
            }
        }
    }

    private companion object {
        const val MAX_RESPONSE_BYTES = 8 * 1024 * 1024
    }
}

/**
 * Native adapter for Novelia's public JSON API.
 *
 * It deliberately uses the non-R18 public search filter and only consumes chapter text
 * already returned by the API. It does not log in, execute source scripts, or unlock paid
 * chapters. Chinese translation is preferred; Japanese source text is the fallback.
 */
class NoveliaNovelSourceEngine(
    private val transport: NoveliaApiTransport = OkHttpNoveliaApiTransport()
) : NovelSourceEngine {
    override val engineId: String = "novelia-native-json-v1"

    override suspend fun test(source: SourceDescriptor): SourceTestReport {
        val checkedAt = System.currentTimeMillis()
        var stage = "SEARCH"
        return try {
            val hits = search(source, NovelSearchRequest(CHECK_KEYWORD))
            require(hits.isNotEmpty()) { "Novelia 首页书籍列表没有返回可读结果" }

            var accepted: Pair<NovelChapter, NovelContent>? = null
            var inspectedChapterCount = 0
            val failures = mutableListOf<String>()
            for (hit in hits.take(MAX_CONTENT_TEST_BOOKS)) {
                val detail = try {
                    stage = "DETAIL"
                    loadDetail(source, hit.detailUrl)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    failures += (hit.title + "：详情失败 " + (error.message ?: "未知错误"))
                    continue
                }

                val chapters = try {
                    stage = "TOC"
                    loadChapters(source, detail)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    failures += (hit.title + "：目录失败 " + (error.message ?: "未知错误"))
                    continue
                }
                if (chapters.isEmpty()) {
                    failures += (hit.title + "：目录为空")
                    continue
                }

                for (chapter in chapters.take(MAX_CONTENT_TEST_CHAPTERS)) {
                    inspectedChapterCount++
                    val content = try {
                        stage = "CONTENT"
                        loadContent(source, chapter)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        failures += (chapter.title + "：" + (error.message ?: "正文读取失败"))
                        continue
                    }
                    if (content.text.isNotBlank()) {
                        accepted = chapter to content
                        break
                    }
                    failures += (chapter.title + "：正文为空")
                }
                if (accepted != null) break
            }

            val result = accepted ?: throw IllegalStateException(
                "抽检前 " + minOf(hits.size, MAX_CONTENT_TEST_BOOKS) + " 部作品、" +
                    inspectedChapterCount + " 章均未取得可读正文；" +
                    failures.joinToString("；").take(500)
            )
            SourceTestReport(
                sourceId = source.id,
                family = SourceFamily.NOVEL,
                verification = SourceVerification.CONTENT_PASSED,
                stage = "CONTENT",
                checkedAtEpochMs = checkedAt,
                safeMessage = "完整链路通过：搜索 " + hits.size + " 条，抽检 " +
                    inspectedChapterCount + " 章，正文通过「" + result.first.title +
                    "」（" + result.second.text.length + " 字）"
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            SourceTestReport(
                sourceId = source.id,
                family = SourceFamily.NOVEL,
                verification = SourceVerification.FAILED,
                stage = stage,
                checkedAtEpochMs = checkedAt,
                safeMessage = error.message ?: "Novelia 接口验收失败"
            )
        }
    }

    override suspend fun search(
        source: SourceDescriptor,
        request: NovelSearchRequest
    ): List<NovelSearchHit> {
        // Novelia's home/list API intentionally uses an empty query; the search UI may still
        // provide a non-empty keyword, while source verification uses the public general feed.
        require(request.keyword.length <= 200) { "搜索关键词过长" }
        require(request.page >= 1) { "页码必须从 1 开始" }
        val url = BASE_URL.toHttpUrl().newBuilder()
            .addPathSegments("api/novel")
            .addQueryParameter("page", (request.page - 1).toString())
            .addQueryParameter("pageSize", PAGE_SIZE.toString())
            .addQueryParameter("query", request.keyword)
            .addQueryParameter("provider", PROVIDERS)
            .addQueryParameter("type", "0")
            .addQueryParameter("level", "0")
            .addQueryParameter("translate", "0")
            .addQueryParameter("sort", "0")
            .build()
            .toString()
        val root = fetchJson(url).asObject("搜索响应")
        val items = root.array("items")
            ?: (root["data"] as? JsonObject)?.array("items")
            ?: throw IllegalStateException("搜索响应缺少 items 列表")
        return items.mapNotNull { item ->
            val row = item as? JsonObject ?: return@mapNotNull null
            val title = row.firstString("titleZh", "titleJp", "title")
            val provider = row.string("providerId")
            val novelId = row.string("novelId")
            if (title.isBlank() || !isSafePathSegment(provider) || !isSafePathSegment(novelId)) {
                null
            } else {
                NovelSearchHit(
                    sourceId = source.id,
                    title = title,
                    author = row.authorText(),
                    detailUrl = novelUrl(provider, novelId),
                    coverUrl = resolveHttps(row.firstString("cover", "coverUrl")),
                    latestChapter = row.firstString("lastChapter", "latestChapterTitle").ifBlank { null }
                )
            }
        }
    }

    override suspend fun loadDetail(
        source: SourceDescriptor,
        detailUrl: String
    ): NovelDetail {
        val safeUrl = validateNovelUrl(detailUrl)
        val root = fetchJson(safeUrl).asObject("详情响应")
        val meta = (root["series"] as? JsonObject) ?: (root["article"] as? JsonObject) ?: root
        val title = meta.firstString("titleZh", "titleJp", "title", "name")
        require(title.isNotBlank()) { "详情接口没有返回书名" }
        return NovelDetail(
            sourceId = source.id,
            title = title,
            author = meta.authorText(),
            description = meta.firstString("introductionZh", "introductionJp", "introduction", "intro", "summary")
                .ifBlank { null },
            coverUrl = resolveHttps(meta.firstString("cover", "coverUrl")),
            chapterIndexUrl = safeUrl
        )
    }

    override suspend fun loadChapters(
        source: SourceDescriptor,
        detail: NovelDetail
    ): List<NovelChapter> {
        val detailUrl = validateNovelUrl(detail.chapterIndexUrl)
        val root = fetchJson(detailUrl).asObject("目录响应")
        val toc = root.array("toc")
            ?: (root["series"] as? JsonObject)?.array("articles")
            ?: (root["article"] as? JsonObject)?.array("toc")
            ?: throw IllegalStateException("详情接口缺少 toc 章节目录")

        var volumeTitle: String? = null
        val chapters = mutableListOf<NovelChapter>()
        toc.forEach { item ->
            val row = item as? JsonObject ?: return@forEach
            val chapterId = row.string("chapterId")
            val title = row.firstString("titleZh", "titleJp", "title", "name")
            if (chapterId.isBlank()) {
                if (title.isNotBlank()) volumeTitle = title
                return@forEach
            }
            if (!isSafePathSegment(chapterId) || title.isBlank()) return@forEach
            val displayTitle = if (volumeTitle.isNullOrBlank()) title else volumeTitle + " · " + title
            chapters += NovelChapter(
                title = displayTitle,
                url = detailUrl.trimEnd('/') + "/chapter/" + chapterId,
                order = chapters.size
            )
        }
        return chapters
    }

    override suspend fun loadContent(
        source: SourceDescriptor,
        chapter: NovelChapter
    ): NovelContent = loadContent(source, chapter, NovelReadingOptions())

    override suspend fun loadContent(
        source: SourceDescriptor,
        chapter: NovelChapter,
        options: NovelReadingOptions
    ): NovelContent {
        val url = validateChapterUrl(chapter.url)
        val root = fetchJson(url).asObject("章节正文响应")
        val canRead = root.boolean("can_read") ?: root.boolean("canRead")
        val isUnlocked = root.boolean("is_unlocked") ?: root.boolean("isUnlocked")
        val unlockPrice = root.number("unlock_price") ?: root.number("unlockPrice") ?: 0.0
        if (canRead == false || (isUnlocked == false && unlockPrice > 0.0)) {
            throw IllegalStateException("该章节受站点权限或付费限制；阅读器不会尝试绕过")
        }

        val original = root.stringArray("paragraphs")
        val fallbackOrder = listOf(
            options.translationEngine,
            NovelTranslationEngine.SAKURA,
            NovelTranslationEngine.GPT,
            NovelTranslationEngine.YOUDAO,
            NovelTranslationEngine.BAIDU
        ).distinct()
        val availableTranslation = fallbackOrder.mapNotNull { candidate ->
            root.stringArray(candidate.responseField)
                .takeIf { paragraphs -> paragraphs.any { it.isNotBlank() } }
                ?.let { candidate to it }
        }.firstOrNull()
        val actualEngine = availableTranslation?.first
        // Keep empty entries so translation and original paragraphs stay aligned by index.
        val translated = availableTranslation?.second.orEmpty()
        val hasOriginal = original.any { it.isNotBlank() }
        val hasTranslation = translated.any { it.isNotBlank() }
        fun renderParagraphs(paragraphs: List<String>): String =
            paragraphs.filter { it.isNotBlank() }.joinToString("\n\n")

        val text = when (options.contentMode) {
            NovelContentMode.CHINESE -> when {
                hasTranslation -> renderParagraphs(translated)
                hasOriginal -> "【日文原文】\n" + renderParagraphs(original)
                else -> ""
            }
            NovelContentMode.JAPANESE -> when {
                hasOriginal -> renderParagraphs(original)
                hasTranslation -> renderParagraphs(translated)
                else -> ""
            }
            NovelContentMode.BILINGUAL -> when {
                hasOriginal && hasTranslation -> buildList {
                    repeat(maxOf(original.size, translated.size)) { index ->
                        translated.getOrNull(index)?.takeIf { it.isNotBlank() }?.let { add(it) }
                        original.getOrNull(index)?.takeIf { it.isNotBlank() }?.let { add(it) }
                    }
                }.joinToString("\n\n")
                hasTranslation -> renderParagraphs(translated)
                hasOriginal -> renderParagraphs(original)
                else -> ""
            }
        }
        require(text.isNotBlank()) { "该章节没有可读取的原文或翻译" }

        val notices = buildList {
            if (options.contentMode == NovelContentMode.JAPANESE &&
                !hasOriginal && hasTranslation
            ) add("本章没有日文原文，已回退显示" + (actualEngine?.label ?: "现有") + "译文")
            if (options.contentMode != NovelContentMode.JAPANESE &&
                actualEngine != null && actualEngine != options.translationEngine
            ) add("本章没有" + options.translationEngine.label + "译文，已回退到" + actualEngine.label)
            if (options.contentMode == NovelContentMode.BILINGUAL && !hasOriginal && hasTranslation) {
                add("本章缺少日文原文，当前仅显示中文译文")
            }
            if (options.contentMode == NovelContentMode.BILINGUAL && !hasTranslation && hasOriginal) {
                add("本章缺少中文译文，当前仅显示日文原文")
            }
            if (options.contentMode == NovelContentMode.CHINESE && !hasTranslation && hasOriginal) {
                add("本章没有可用的中文机翻，已回退显示日文原文")
            }
        }
        val notice = notices.distinct().joinToString("；").ifBlank { null }
        val engineLabel = when {
            options.contentMode == NovelContentMode.JAPANESE && hasOriginal -> "日文原文"
            actualEngine != null -> actualEngine.label
            else -> "日文原文"
        }
        return NovelContent(
            title = chapter.title,
            text = text,
            nextPageUrl = null,
            previousPageUrl = null,
            pagesLoaded = 1,
            isTruncated = false,
            translationEngineLabel = engineLabel,
            contentModeLabel = options.contentMode.label,
            translationNotice = notice
        )
    }

    private suspend fun fetchJson(url: String): JsonElement {
        val raw = transport.get(url)
        return runCatching { Json.parseToJsonElement(raw) }.getOrElse {
            throw IllegalStateException("Novelia API 返回了无效 JSON")
        }
    }

    private fun validateNovelUrl(value: String): String {
        val url = value.toHttpUrlOrNull() ?: throw IllegalArgumentException("Novelia 书籍 URL 无效")
        require(url.isHttps && url.host == HOST && url.username.isEmpty() && url.password.isEmpty()) {
            "书籍详情仅允许固定 Novelia HTTPS 主机"
        }
        val segments = url.encodedPathSegments
        val apiIndex = segments.indexOf("api")
        require(apiIndex >= 0 && segments.getOrNull(apiIndex + 1) == "novel" &&
            isSafePathSegment(segments.getOrNull(apiIndex + 2).orEmpty()) &&
            isSafePathSegment(segments.getOrNull(apiIndex + 3).orEmpty())) {
            "Novelia 书籍 URL 路径无效"
        }
        return url.toString()
    }

    private fun validateChapterUrl(value: String): String {
        val url = value.toHttpUrlOrNull() ?: throw IllegalArgumentException("Novelia 章节 URL 无效")
        require(url.isHttps && url.host == HOST && url.username.isEmpty() && url.password.isEmpty()) {
            "章节正文仅允许固定 Novelia HTTPS 主机"
        }
        val segments = url.encodedPathSegments
        val apiIndex = segments.indexOf("api")
        require(apiIndex >= 0 && segments.getOrNull(apiIndex + 1) == "novel" &&
            isSafePathSegment(segments.getOrNull(apiIndex + 2).orEmpty()) &&
            isSafePathSegment(segments.getOrNull(apiIndex + 3).orEmpty()) &&
            segments.getOrNull(apiIndex + 4) == "chapter" &&
            isSafePathSegment(segments.getOrNull(apiIndex + 5).orEmpty())) {
            "Novelia 章节 URL 路径无效"
        }
        return url.toString()
    }

    private fun novelUrl(provider: String, novelId: String): String =
        BASE_URL + "/api/novel/" + provider + "/" + novelId

    private fun resolveHttps(value: String): String? {
        if (value.isBlank()) return null
        val resolved = BASE_URL.toHttpUrl().resolve(value) ?: return null
        return resolved.takeIf { it.isHttps && it.username.isEmpty() && it.password.isEmpty() }?.toString()
    }

    private fun isSafePathSegment(value: String): Boolean =
        value.isNotBlank() && value.length <= 128 && value.all {
            it.isLetterOrDigit() || it == '-' || it == '_'
        }

    private fun JsonElement.asObject(label: String): JsonObject =
        this as? JsonObject ?: throw IllegalStateException(label + "不是 JSON 对象")

    private fun JsonObject.string(name: String): String =
        (this[name] as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun JsonObject.firstString(vararg names: String): String =
        names.asSequence().map { string(it) }.firstOrNull { it.isNotBlank() }.orEmpty()

    private fun JsonObject.array(name: String): JsonArray? = this[name] as? JsonArray

    private fun JsonObject.stringArray(name: String): List<String> =
        (this[name] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }.orEmpty()

    private fun JsonObject.authorText(): String? {
        val authors = this["authors"] ?: this["author"] ?: return null
        val values = when (authors) {
            is JsonArray -> authors.toList()
            is JsonObject -> listOf(authors)
            is JsonPrimitive -> listOf(authors)
            else -> emptyList()
        }
        return values.mapNotNull { value ->
            when (value) {
                is JsonPrimitive -> value.contentOrNull
                is JsonObject -> value.firstString("name", "authorName", "nickname").ifBlank { null }
                else -> null
            }
        }.map { it.trim() }.filter { it.isNotBlank() }.distinct().joinToString("、").ifBlank { null }
    }

    private fun JsonObject.boolean(name: String): Boolean? =
        (this[name] as? JsonPrimitive)?.booleanOrNull

    private fun JsonObject.number(name: String): Double? =
        (this[name] as? JsonPrimitive)?.doubleOrNull

    companion object {
        const val MAX_CONTENT_TEST_BOOKS = 5
        const val MAX_CONTENT_TEST_CHAPTERS = 5
        const val PAGE_SIZE = 20
        const val PROVIDERS = "kakuyomu,syosetu,novelup,hameln,pixiv,alphapolis"
        const val CHECK_KEYWORD = ""
        const val BASE_URL = "https://books.fishhawk.top"
        const val HOST = "books.fishhawk.top"
        const val LEGACY_SOURCE_HOST = "n.novelia.cc"
        const val BUILTIN_NAME = "Novelia 轻小说机翻（内置）"

        fun supports(source: SourceDescriptor): Boolean =
            source.name == BUILTIN_NAME &&
                source.baseUrl.toHttpUrlOrNull()?.let {
                    it.isHttps && it.host in setOf(HOST, LEGACY_SOURCE_HOST)
                } == true
    }
}
