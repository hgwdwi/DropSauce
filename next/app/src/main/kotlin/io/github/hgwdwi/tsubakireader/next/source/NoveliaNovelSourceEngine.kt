package io.github.hgwdwi.tsubakireader.next.source

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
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
                require(response.isSuccessful) {
                    "Novelia API HTTP " + response.code
                }
                val body = response.body ?: error("Novelia API 响应为空")
                require(body.contentLength() <= MAX_RESPONSE_BYTES || body.contentLength() < 0) {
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
                output.toByteArray().toString(StandardCharsets.UTF_8)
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
            require(hits.isNotEmpty()) { "搜索接口未返回测试关键词结果" }

            stage = "DETAIL"
            val detail = loadDetail(source, hits.first().detailUrl)

            stage = "TOC"
            val chapters = loadChapters(source, detail)
            require(chapters.isNotEmpty()) { "详情已打开，但目录没有可读章节" }

            stage = "CONTENT"
            var accepted: Pair<NovelChapter, NovelContent>? = null
            val failures = mutableListOf<String>()
            chapters.take(MAX_CONTENT_TEST_CHAPTERS).forEach { chapter ->
                if (accepted == null) {
                    val attempt = runCatching { loadContent(source, chapter) }
                    val content = attempt.getOrNull()
                    if (content != null && content.text.isNotBlank()) {
                        accepted = chapter to content
                    } else {
                        failures += attempt.exceptionOrNull()?.message ?: "正文为空"
                    }
                }
            }
            val result = accepted ?: throw IllegalStateException(
                "前 " + minOf(chapters.size, MAX_CONTENT_TEST_CHAPTERS) +
                    " 章均未取得可读正文；" + failures.joinToString("；").take(400)
            )
            SourceTestReport(
                sourceId = source.id,
                family = SourceFamily.NOVEL,
                verification = SourceVerification.CONTENT_PASSED,
                stage = "CONTENT",
                checkedAtEpochMs = checkedAt,
                safeMessage = "完整链路通过：搜索 " + hits.size + " 条，目录 " + chapters.size +
                    " 章，正文通过「" + result.first.title + "」（" + result.second.text.length + " 字）"
            )
        } catch (error: Throwable) {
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
        require(request.keyword.isNotBlank()) { "搜索关键词不能为空" }
        require(request.page >= 1) { "页码必须从 1 开始" }
        val url = BASE_URL.toHttpUrl().newBuilder()
            .addPathSegments("api/novel")
            .addQueryParameter("page", (request.page - 1).toString())
            .addQueryParameter("pageSize", PAGE_SIZE.toString())
            .addQueryParameter("query", request.keyword)
            .addQueryParameter("provider", PROVIDERS)
            .addQueryParameter("type", "0")
            .addQueryParameter("level", "1")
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
    ): NovelContent {
        val url = validateChapterUrl(chapter.url)
        val root = fetchJson(url).asObject("章节正文响应")
        val canRead = root.boolean("can_read") ?: root.boolean("canRead")
        val isUnlocked = root.boolean("is_unlocked") ?: root.boolean("isUnlocked")
        val unlockPrice = root.number("unlock_price") ?: root.number("unlockPrice") ?: 0.0
        if (canRead == false || (isUnlocked == false && unlockPrice > 0.0)) {
            throw IllegalStateException("该章节受站点权限或付费限制；阅读器不会尝试绕过")
        }

        val translated = listOf("sakuraParagraphs", "baiduParagraphs", "youdaoParagraphs")
            .asSequence()
            .map { root.stringArray(it) }
            .firstOrNull { it.isNotEmpty() }
        val original = root.stringArray("paragraphs")
        val plainContent = root.firstString("content", "text")
        val paragraphs = translated ?: original
        val text = when {
            paragraphs.isNotEmpty() -> paragraphs.joinToString("\n\n")
            plainContent.isNotBlank() -> plainContent
            else -> ""
        }
        require(text.isNotBlank()) { "章节没有可读取的翻译或原文" }
        val rendered = if (translated == null && original.isNotEmpty()) "【日文原文】\n" + text else text
        return NovelContent(
            title = chapter.title,
            text = rendered,
            nextPageUrl = null,
            previousPageUrl = null,
            pagesLoaded = 1,
            isTruncated = false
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
        names.asSequence().map(::string).firstOrNull(String::isNotBlank).orEmpty()

    private fun JsonObject.array(name: String): JsonArray? = this[name] as? JsonArray

    private fun JsonObject.stringArray(name: String): List<String> =
        (this[name] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }
            ?.filter(String::isNotBlank).orEmpty()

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
        }.map(String::trim).filter(String::isNotBlank).distinct().joinToString("、").ifBlank { null }
    }

    private fun JsonObject.boolean(name: String): Boolean? =
        (this[name] as? JsonPrimitive)?.booleanOrNull

    private fun JsonObject.number(name: String): Double? =
        (this[name] as? JsonPrimitive)?.doubleOrNull

    private companion object {
        const val MAX_CONTENT_TEST_CHAPTERS = 5
        const val PAGE_SIZE = 20
        const val PROVIDERS = "kakuyomu,syosetu,novelup,hameln,pixiv,alphapolis"
        const val CHECK_KEYWORD = "驯兽师少女的逃亡日记"
        const val BASE_URL = "https://n.novelia.cc"
        const val HOST = "n.novelia.cc"
        const val BUILTIN_NAME = "Novelia 轻小说机翻（内置）"

        fun supports(source: SourceDescriptor): Boolean =
            source.name == BUILTIN_NAME &&
                source.baseUrl.toHttpUrlOrNull()?.let { it.isHttps && it.host == HOST } == true
    }
}

class CompositeNovelSourceEngine(
    private val legado: NovelSourceEngine,
    private val novelia: NovelSourceEngine
) : NovelSourceEngine {
    override val engineId: String = "novel-source-dispatch-v1"

    private fun delegate(source: SourceDescriptor): NovelSourceEngine =
        if (NoveliaNovelSourceEngine.supports(source)) novelia else legado

    override suspend fun test(source: SourceDescriptor): SourceTestReport = delegate(source).test(source)

    override suspend fun search(
        source: SourceDescriptor,
        request: NovelSearchRequest
    ): List<NovelSearchHit> = delegate(source).search(source, request)

    override suspend fun loadDetail(source: SourceDescriptor, detailUrl: String): NovelDetail =
        delegate(source).loadDetail(source, detailUrl)

    override suspend fun loadChapters(source: SourceDescriptor, detail: NovelDetail): List<NovelChapter> =
        delegate(source).loadChapters(source, detail)

    override suspend fun loadContent(source: SourceDescriptor, chapter: NovelChapter): NovelContent =
        delegate(source).loadContent(source, chapter)
}
