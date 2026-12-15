package io.github.hgwdwi.tsubakireader.next.source

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.URLEncoder
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Safe Legado subset: HTTP GET/POST, declared response charsets, CSS and a bounded JSONPath subset.
 * Imported JavaScript, arbitrary XPath functions, browser automation and anti-bot flows are never executed.
 */
class LegadoNovelSourceEngine(
    private val transport: LegadoHtmlTransport = OkHttpLegadoHtmlTransport()
) : NovelSourceEngine {

    override val engineId: String = "legado-css"

    private companion object {
        const val MAX_TOC_PAGES = 20
        const val MAX_CONTENT_PAGES = 20
        const val MAX_CONTENT_TEST_CHAPTERS = 5
        const val MAX_TEST_WORKS = 2
    }

    override suspend fun test(source: SourceDescriptor): SourceTestReport {
        val now = System.currentTimeMillis()
        var stage = "BASE_URL"
        return runCatching {
            val config = LegadoSourceConfig.parse(source)
            val html = transport.get(config.baseUrl, config.headers, config.responseCharsetName())
            require(html.isNotBlank()) { "来源首页返回空内容" }

            val checkKeyword = config.ruleObject("ruleSearch").string("checkKeyWord").trim()
            if (checkKeyword.isBlank()) {
                SourceTestReport(
                    sourceId = source.id,
                    family = SourceFamily.NOVEL,
                    verification = SourceVerification.CONNECTIVITY_PASSED,
                    stage = stage,
                    checkedAtEpochMs = now,
                    safeMessage = "首页连通；尚未验证搜索、目录和正文"
                )
            } else {
                stage = "SEARCH"
                val hits = search(source, NovelSearchRequest(checkKeyword))
                require(hits.isNotEmpty()) { "完整验收失败：测试关键词「$checkKeyword」没有搜索结果" }

                val workCandidates = hits.distinctBy { it.detailUrl }.take(MAX_TEST_WORKS)
                val workFailures = mutableListOf<String>()
                var verifiedReport: SourceTestReport? = null
                for ((workIndex, hit) in workCandidates.withIndex()) {
                    try {
                        stage = "DETAIL"
                        val detail = loadDetail(source, hit.detailUrl)

                        stage = "TOC"
                        val chapters = loadChapters(source, detail)
                        require(chapters.isNotEmpty()) { "详情已打开，但没有提取到章节目录" }

                        stage = "CONTENT"
                        val contentCandidates = chapters.take(MAX_CONTENT_TEST_CHAPTERS)
                        val contentFailures = mutableListOf<String>()
                        val requiredConsecutive = minOf(2, chapters.size)
                        val verified = mutableListOf<Pair<NovelChapter, NovelContent>>()
                        val seenContent = mutableSetOf<String>()
                        for (chapter in contentCandidates) {
                            val attempt = runCatching { loadContent(source, chapter) }
                            val candidate = attempt.getOrNull()
                            val error = attempt.exceptionOrNull()
                            if (error is kotlinx.coroutines.CancellationException) throw error
                            val rejection = candidate?.let {
                                when {
                                    it.isTruncated -> "正文分页未完整结束"
                                    NovelContentAcceptance.fingerprint(it.text) in seenContent -> "不同章节返回重复正文"
                                    else -> NovelContentAcceptance.rejectionReason(it.text)
                                }
                            }
                            if (candidate != null && rejection == null) {
                                seenContent += NovelContentAcceptance.fingerprint(candidate.text)
                                verified += chapter to candidate
                                if (verified.size >= requiredConsecutive) break
                            } else {
                                verified.clear()
                                contentFailures += "第 ${chapter.order + 1} 章：" +
                                    (error?.message ?: rejection ?: "正文为空")
                            }
                        }
                        if (verified.size < requiredConsecutive) throw LegadoSourceException(
                            "CONTENT",
                            "前 ${contentCandidates.size} 章未找到连续 ${requiredConsecutive} 章有效且不重复的正文；" +
                                contentFailures.joinToString("；").take(500)
                        )
                        val verifiedChapter = verified.first().first
                        verifiedReport = SourceTestReport(
                            sourceId = source.id,
                            family = SourceFamily.NOVEL,
                            verification = SourceVerification.CONTENT_PASSED,
                            stage = stage,
                            checkedAtEpochMs = now,
                            safeMessage = "完整链路通过：搜索 ${hits.size} 条，第 ${workIndex + 1} 部作品，目录 ${chapters.size} 章，正文通过第 ${verifiedChapter.order + 1} 章起连续 ${verified.size} 章（共 ${verified.sumOf { it.second.text.length }} 字，${verified.sumOf { it.second.pagesLoaded }} 页，有效字符 ${verified.sumOf { NovelContentAcceptance.meaningfulCharacters(it.second.text) }}）"
                        )
                        break
                    } catch (error: kotlinx.coroutines.CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        workFailures += "第 ${workIndex + 1} 部作品 / $stage：" +
                            (error.message ?: "验收失败").take(500)
                    }
                }
                verifiedReport ?: throw LegadoSourceException(
                    stage, "已尝试 ${workCandidates.size} 部作品，均未通过完整验收；" +
                        workFailures.joinToString("；").take(1100)
                )
            }
        }.getOrElse { error ->
            if (error is kotlinx.coroutines.CancellationException) throw error
            SourceTestReport(
                sourceId = source.id,
                family = SourceFamily.NOVEL,
                verification = SourceVerification.FAILED,
                stage = stage,
                checkedAtEpochMs = now,
                safeMessage = error.message ?: "连接失败"
            )
        }
    }

    override suspend fun search(
        source: SourceDescriptor,
        request: NovelSearchRequest
    ): List<NovelSearchHit> {
        require(request.keyword.isNotBlank()) { "搜索关键词不能为空" }
        require(request.page >= 1) { "页码必须从 1 开始" }

        val config = LegadoSourceConfig.parse(source)
        if (LkNovelJsonDecoder.applies(config.baseUrl)) {
            val url = LkPublicDirectory.searchUrl(config.baseUrl, request.keyword, request.page)
            val response = transport.get(url, config.headers, "UTF-8")
            return LkPublicDirectory.searchHits(Jsoup.parse(response, url), source.id, url)
        }
        val requestSpec = config.searchRequest(request.keyword, request.page)
        val response = when (requestSpec.method) {
            "GET" -> transport.get(requestSpec.url, requestSpec.headers, requestSpec.charsetName)
            "POST" -> transport.post(
                requestSpec.url, requestSpec.body.orEmpty(), requestSpec.headers,
                requestSpec.charsetName, requestSpec.contentType.orEmpty()
            )
            else -> error("不支持的搜索请求方法")
        }
        val rules = config.ruleObject("ruleSearch")
        val listRule = rules.requiredString("bookList", "ruleSearch.bookList")
        val document = parseRuleDocument(
            response, requestSpec.url,
            listOf(listRule, rules.string("name"), rules.string("bookUrl"),
                rules.string("author"), rules.string("coverUrl"), rules.string("lastChapter"))
        )
        val rows = selectRuleRows(document, listRule)
        val results = rows.mapNotNull { row ->
            val title = ruleValue(row, rules.string("name"))
            val bookUrl = ruleValue(row, rules.string("bookUrl"))
            if (title.isBlank() || bookUrl.isBlank()) null else NovelSearchHit(
                sourceId = source.id,
                title = title,
                author = ruleValue(row, rules.string("author")).ifBlank { null },
                detailUrl = config.resolve(bookUrl.lineSequence().first(), requestSpec.url),
                coverUrl = config.resolveOrNull(
                    ruleValue(row, rules.string("coverUrl")).lineSequence().first(), requestSpec.url
                ),
                latestChapter = ruleValue(row, rules.string("lastChapter")).ifBlank { null }
            )
        }
        if (rows.isNotEmpty() && results.isEmpty()) {
            throw LegadoSourceException(
                "SEARCH_PARSE",
                "找到 " + rows.size + " 个候选条目，但无法同时提取书名和详情链接；请检查 ruleSearch.name / bookUrl"
            )
        }
        return results
    }

    override suspend fun loadDetail(
        source: SourceDescriptor,
        detailUrl: String
    ): NovelDetail {
        val config = LegadoSourceConfig.parse(source)
        val absoluteUrl = config.resolve(detailUrl)
        val response = transport.get(absoluteUrl, config.headers, config.responseCharsetName())
        val rules = config.ruleObject("ruleBookInfo")
        if (LkNovelJsonDecoder.applies(config.baseUrl) && LkPublicDirectory.isBookUrl(absoluteUrl))
            return LkPublicDirectory.detail(Jsoup.parse(response, absoluteUrl), source.id, absoluteUrl)
        if (LkNovelJsonDecoder.applies(config.baseUrl) && rules.string("init").contains("window.__NUXT__"))
            return LkNovelJsonDecoder.detail(response, source.id, absoluteUrl)
        val document = parseRuleDocument(
            response, absoluteUrl,
            listOf(rules.string("name"), rules.string("author"), rules.string("intro"),
                rules.string("coverUrl"), rules.string("tocUrl"))
        )
        val title = ruleValue(document, rules.string("name"))
            .ifBlank { (document as? LegadoRuleDocument.Html)?.element?.selectFirst("h1")?.text().orEmpty() }
        require(title.isNotBlank()) {
            "DETAIL_PARSE: 无法提取书名；请检查 ruleBookInfo.name"
        }
        val tocRule = rules.string("tocUrl")
        val toc = if (Wenku8StaticDirectory.applies(config.baseUrl) && tocRule == "text.小说目录@href") {
            val html = document as? LegadoRuleDocument.Html
                ?: throw LegadoSourceException("DETAIL_PARSE", "文库目录链接要求 HTML 响应")
            Wenku8StaticDirectory.directoryUrl(html.element, absoluteUrl, config.baseUrl)
                ?: throw LegadoSourceException("DETAIL_PARSE", "未找到唯一的同域小说目录链接")
        } else ruleValue(document, tocRule).lineSequence().first()
        return NovelDetail(
            sourceId = source.id,
            title = title,
            author = ruleValue(document, rules.string("author")).ifBlank { null },
            description = ruleValue(document, rules.string("intro")).ifBlank { null },
            coverUrl = config.resolveOrNull(ruleValue(document, rules.string("coverUrl")), absoluteUrl),
            chapterIndexUrl = config.resolve(toc.ifBlank { absoluteUrl }, absoluteUrl)
        )
    }

    override suspend fun loadChapters(
        source: SourceDescriptor,
        detail: NovelDetail
    ): List<NovelChapter> {
        val config = LegadoSourceConfig.parse(source)
        val rules = config.ruleObject("ruleToc")
        val listRule = rules.requiredString("chapterList", "ruleToc.chapterList")
        val chapterNameRule = rules.string("chapterName")
        val chapterUrlRule = rules.string("chapterUrl")
        val nextTocRule = rules.string("nextTocUrl")
        var pageUrl = config.resolve(detail.chapterIndexUrl)
        if (LkNovelJsonDecoder.applies(config.baseUrl) && LkPublicDirectory.isBookUrl(pageUrl)) {
            val response = transport.get(pageUrl, config.headers, config.responseCharsetName())
            return LkPublicDirectory.chapters(Jsoup.parse(response, pageUrl), pageUrl)
        }
        if (MasiroStaticDirectory.applies(config.baseUrl) && listRule.contains("f-chapters-json") &&
            listRule.contains("chapters-json")) {
            require(MasiroStaticDirectory.applies(pageUrl)) { "Masiro 目录链接超出允许域名" }
            val response = transport.get(pageUrl, config.headers, config.responseCharsetName())
            return MasiroStaticDirectory.chapters(Jsoup.parse(response, pageUrl), config.baseUrl)
        }
        if (LkNovelJsonDecoder.applies(config.baseUrl) && listRule.contains("window.__NUXT__")) {
            require(LkNovelJsonDecoder.applies(pageUrl)) { "LK 目录链接超出允许域名" }
            val response = transport.get(pageUrl, config.headers, config.responseCharsetName())
            return LkNovelJsonDecoder.chapters(response, config.baseUrl)
        }
        val visitedPages = linkedSetOf<String>()
        val chapters = mutableListOf<NovelChapter>()

        repeat(MAX_TOC_PAGES) {
            if (!visitedPages.add(pageUrl)) return chapters.distinctBy { it.url }.mapIndexed { index, chapter -> chapter.copy(order = index) }
            val response = transport.get(pageUrl, config.headers, config.responseCharsetName())
            val document = parseRuleDocument(
                response, pageUrl, listOf(listRule, chapterNameRule, chapterUrlRule, nextTocRule)
            )
            if (Wenku8StaticDirectory.applies(config.baseUrl) &&
                listRule == "class.css@tag.td" && chapterUrlRule == "tag.a@href" &&
                chapterNameRule == "text" && nextTocRule.isBlank()) {
                val html = document as? LegadoRuleDocument.Html
                    ?: throw LegadoSourceException("TOC_PARSE", "文库目录要求 HTML 响应")
                val publicChapters = Wenku8StaticDirectory.chapters(html.element, pageUrl, config.baseUrl)
                if (publicChapters.isEmpty()) throw LegadoSourceException("TOC_PARSE", "未提取到同域可访问章节链接")
                return publicChapters
            }
            val rows = selectRuleRows(document, listRule)
            val pageChapters = rows.mapNotNull { row ->
                val title = ruleValue(row, chapterNameRule)
                val url = ruleValue(row, chapterUrlRule).lineSequence().first()
                if (title.isBlank() || url.isBlank()) null
                else NovelChapter(title = title, url = config.resolve(url, pageUrl), order = chapters.size)
            }

            if (rows.isNotEmpty() && pageChapters.isEmpty()) {
                throw LegadoSourceException(
                    "TOC_PARSE",
                    "目录候选节点有 " + rows.size + " 个，但未提取到章节标题和链接"
                )
            }
            chapters += pageChapters

            if (nextTocRule.isBlank()) return chapters.distinctBy { it.url }.mapIndexed { index, chapter -> chapter.copy(order = index) }
            val next = ruleValue(document, nextTocRule).lineSequence().first()
            if (next.isBlank()) return chapters.distinctBy { it.url }.mapIndexed { index, chapter -> chapter.copy(order = index) }
            val nextUrl = config.resolve(next, pageUrl)
            if (nextUrl in visitedPages) return chapters.distinctBy { it.url }.mapIndexed { index, chapter -> chapter.copy(order = index) }
            pageUrl = nextUrl
        }
        return chapters.distinctBy { it.url }.mapIndexed { index, chapter -> chapter.copy(order = index) }
    }

    override suspend fun loadContent(
        source: SourceDescriptor,
        chapter: NovelChapter
    ): NovelContent {
        val config = LegadoSourceConfig.parse(source)
        val rules = config.ruleObject("ruleContent")
        if (chapter.locked) throw LegadoSourceException("CONTENT_ACCESS", "章节受限；不会自动解锁")
        if (LkNovelJsonDecoder.applies(config.baseUrl) && LkPublicDirectory.isReaderUrl(config.resolve(chapter.url))) {
            val url = config.resolve(chapter.url)
            val response = transport.get(url, config.headers, config.responseCharsetName())
            val document = Jsoup.parse(response, url)
            // Observed in the public LK raw-HTML probe. Exclude navigation and comments.
            val container = document.select(".reader-text").singleOrNull()
                ?: throw LegadoSourceException("LK_PUBLIC_CONTENT", "未找到唯一公开正文容器")
            val text = normalizeContent(container.outerHtml())
            if (text.isBlank() || NovelContentAcceptance.isAccessNotice(text))
                throw LegadoSourceException("CONTENT_ACCESS", "正文为空或需要访问权限")
            return NovelContent(chapter.title, text, null, null,
                isTruncated = NovelContentAcceptance.hasIncompleteNotice(text))
        }
        val declaredContentRule = rules.requiredString("content", "ruleContent.content")
        if (MasiroStaticDirectory.applies(config.baseUrl) && declaredContentRule.contains(".nvl-content")) {
            val url = config.resolve(chapter.url)
            require(MasiroStaticDirectory.applies(url)) { "Masiro 正文链接超出允许域名" }
            val response = transport.get(url, config.headers, config.responseCharsetName())
            val document = Jsoup.parse(response, url)
            MasiroStaticDirectory.rejectAccess(document)
            val text = LegadoCssRuleEvaluator.value(document, "@css:.nvl-content@all").let(::normalizeContent)
            if (text.isBlank() || NovelContentAcceptance.isAccessNotice(text))
                throw LegadoSourceException("CONTENT_ACCESS", "没有可读取正文或访问受限")
            return NovelContent(chapter.title, text, null, null,
                isTruncated = NovelContentAcceptance.hasIncompleteNotice(text))
        }
        if (LkNovelJsonDecoder.applies(config.baseUrl) && declaredContentRule.contains("window.__NUXT__")) {
            val url = config.resolve(chapter.url)
            require(LkNovelJsonDecoder.applies(url)) { "LK 正文链接超出允许域名" }
            val response = transport.get(url, config.headers, config.responseCharsetName())
            val content = LkNovelJsonDecoder.content(response, chapter.copy(url = url))
            return content.copy(isTruncated = content.isTruncated ||
                NovelContentAcceptance.hasIncompleteNotice(content.text))
        }
        val nativeBilinovelPagination = BilinovelPublicPagination.applies(config.baseUrl, rules.string("nextContentUrl"))
        val contentRule = if (nativeBilinovelPagination) "@css:#acontent@all" else declaredContentRule
        val visitedPages = linkedSetOf<String>()
        val contentPages = mutableListOf<String>()
        val seenPageContent = mutableSetOf<String>()
        var invalidPagination = false
        var pageUrl = config.resolve(chapter.url)
        var previousPageUrl: String? = null
        var remainingPageUrl: String? = null

        while (contentPages.size < MAX_CONTENT_PAGES) {
            if (!visitedPages.add(pageUrl)) {
                invalidPagination = true
                remainingPageUrl = null
                break
            }
            val response = transport.get(pageUrl, config.headers, config.responseCharsetName())
            val document = parseRuleDocument(
                response, pageUrl, listOf(contentRule, rules.string("nextContentUrl"),
                    rules.string("preContentUrl"))
            )
            val pageText = ruleValues(document, contentRule)
                .joinToString("\n")
                .let(::normalizeContent)
            if (pageText.isBlank()) {
                val diagnostic = when (document) {
                    is LegadoRuleDocument.Html -> {
                        val root = document.element
                        val title = root.selectFirst("title")?.text().orEmpty().take(80)
                        val bodyText = root.selectFirst("body")?.text() ?: root.text()
                        val accessHint = listOf("登录", "登入", "login", "cloudflare", "access denied", "verify you are human")
                            .firstOrNull { bodyText.contains(it, ignoreCase = true) }
                        "页面标题=${title.ifBlank { "未提供" }}，页面可见文本=${bodyText.length}字" +
                            (accessHint?.let { "，访问提示=$it" } ?: "")
                    }
                    is LegadoRuleDocument.Json -> "响应为 JSON"
                }
                throw LegadoSourceException(
                    "CONTENT_PARSE",
                    "正文规则未提取到文本；$diagnostic；请检查 ruleContent.content 或章节访问权限"
                )
            }
            if (NovelContentAcceptance.isAccessNotice(pageText)) {
                throw LegadoSourceException("CONTENT_PARSE", "正文分页出现访问限制提示")
            }
            if (!seenPageContent.add(NovelContentAcceptance.fingerprint(pageText))) {
                invalidPagination = true
                remainingPageUrl = null
                break
            }
            contentPages += pageText
            // A site's explicit partial-load notice invalidates completeness even
            // when the preceding prose exceeds the acceptance length threshold.
            if (NovelContentAcceptance.hasIncompleteNotice(pageText)) {
                invalidPagination = true
                remainingPageUrl = null
                break
            }

            if (contentPages.size == 1) {
                val previous = ruleValue(document, rules.string("preContentUrl")).lineSequence().first()
                previousPageUrl = config.resolveOrNull(previous, pageUrl)
            }

            val next = if (nativeBilinovelPagination) {
                val html = document as? LegadoRuleDocument.Html
                    ?: throw LegadoSourceException("CONTENT_PAGINATION", "公开分页要求 HTML 响应")
                BilinovelPublicPagination.nextPage(html.element, pageUrl, config.baseUrl).orEmpty()
            } else ruleValue(document, rules.string("nextContentUrl")).lineSequence().first()
            if (next.isBlank()) {
                remainingPageUrl = null
                break
            }
            val resolvedNext = config.resolve(next, pageUrl)
            if (resolvedNext in visitedPages) {
                invalidPagination = true
                remainingPageUrl = null
                break
            }
            remainingPageUrl = resolvedNext
            pageUrl = resolvedNext
        }

        val truncated = invalidPagination || (contentPages.size == MAX_CONTENT_PAGES && remainingPageUrl != null)
        return NovelContent(
            title = chapter.title,
            text = contentPages.joinToString("\n\n"),
            nextPageUrl = remainingPageUrl,
            previousPageUrl = previousPageUrl,
            pagesLoaded = contentPages.size,
            isTruncated = truncated
        )
    }

    private fun parseRuleDocument(
        body: String,
        url: String,
        rules: List<String>
    ): LegadoRuleDocument {
        val jsonMode = rules.any(LegadoJsonRuleEvaluator::isJsonRule)
        if (jsonMode) {
            val root = runCatching { Json.parseToJsonElement(body) }.getOrElse {
                throw LegadoSourceException("JSON_PARSE", "规则要求 JSON 响应，但服务器返回内容不是有效 JSON")
            }
            return LegadoRuleDocument.Json(root)
        }
        return LegadoRuleDocument.Html(Jsoup.parse(body, url))
    }

    private fun selectRuleRows(
        document: LegadoRuleDocument,
        rule: String
    ): List<LegadoRuleDocument> = when (document) {
        is LegadoRuleDocument.Html ->
            LegadoCssRuleEvaluator.selectElements(document.element, rule).map { LegadoRuleDocument.Html(it) }
        is LegadoRuleDocument.Json ->
            LegadoJsonRuleEvaluator.select(document.element, rule).map { LegadoRuleDocument.Json(it) }
    }

    private fun ruleValues(document: LegadoRuleDocument, rule: String): List<String> = when (document) {
        is LegadoRuleDocument.Html -> LegadoCssRuleEvaluator.values(document.element, rule)
        is LegadoRuleDocument.Json -> LegadoJsonRuleEvaluator.values(document.element, rule)
    }

    private fun ruleValue(document: LegadoRuleDocument, rule: String): String =
        ruleValues(document, rule).joinToString("\n")

    private fun normalizeContent(value: String): String {
        val plain = if (Regex("</?[A-Za-z][^>]*>").containsMatchIn(value)) {
            Jsoup.parse(value).apply {
                select("script, style, noscript").remove()
                select("br").forEach { it.before(TextNode("\n")) }
                select("p, div, li, section, article, h1, h2, h3, h4, h5, h6, blockquote, pre, tr")
                    .forEach { it.appendText("\n") }
            }.wholeText()
        } else {
            value
        }
        return plain.replace('\u00a0', ' ')
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }

    private fun LegadoSourceConfig.ruleObject(name: String): JsonObject =
        root[name] as? JsonObject ?: JsonObject(emptyMap())

    private fun JsonObject.string(name: String): String =
        (this[name] as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun JsonObject.requiredString(name: String, path: String): String =
        string(name).takeIf { it.isNotBlank() }
            ?: throw LegadoSourceException("CONFIG", "缺少必需规则：" + path)
}

fun interface LegadoHtmlTransport {
    suspend fun get(url: String, headers: Map<String, String>): String

    suspend fun get(url: String, headers: Map<String, String>, charsetName: String?): String =
        get(url, headers)

    suspend fun post(
        url: String,
        body: String,
        headers: Map<String, String>,
        charsetName: String?,
        contentType: String
    ): String = throw LegadoSourceException("UNSUPPORTED_METHOD", "当前网络传输层不支持 POST 请求")
}

class OkHttpLegadoHtmlTransport(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .build()
) : LegadoHtmlTransport {

    override suspend fun get(url: String, headers: Map<String, String>): String =
        get(url, headers, null)

    override suspend fun get(url: String, headers: Map<String, String>, charsetName: String?): String =
        execute(buildRequest(url, headers).get().build(), charsetName)

    override suspend fun post(
        url: String,
        body: String,
        headers: Map<String, String>,
        charsetName: String?,
        contentType: String
    ): String {
        val charset = charsetName?.let { Charset.forName(it) } ?: StandardCharsets.UTF_8
        val requestBody = body.toByteArray(charset).toRequestBody(contentType.toMediaType())
        return execute(buildRequest(url, headers).post(requestBody).build(), charsetName)
    }

    private fun buildRequest(url: String, headers: Map<String, String>): Request.Builder =
        Request.Builder().url(url).apply {
            headers.forEach { (name, value) ->
                if (name.isNotBlank() && value.isNotBlank()) header(name, value)
            }
            if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
                header("User-Agent", DEFAULT_USER_AGENT)
            }
        }

    private suspend fun execute(request: Request, charsetName: String?): String {
        // GET requests used for reading/searching are idempotent. Retry one transient I/O
        // failure so a brief emulator or upstream stall does not turn a healthy source into
        // a false BASE_URL/SEARCH failure. Never automatically replay POST requests.
        val maxAttempts = if (request.method.equals("GET", ignoreCase = true)) 2 else 1
        for (attempt in 1..maxAttempts) {
            try {
                return withContext(Dispatchers.IO) {
                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) {
                            throw LegadoSourceException(
                                "HTTP", "HTTP " + response.code + "：" + response.request.url.host
                            )
                        }
                        val body = response.body ?: throw LegadoSourceException("HTTP", "响应正文为空")
                        val length = body.contentLength()
                        require(length < 0 || length <= MAX_RESPONSE_BYTES) { "响应正文超过 8 MiB 限制" }
                        val bytes = body.byteStream().use { readBoundedNovelResponse(it, MAX_RESPONSE_BYTES) }
                        val charset = charsetName?.let { Charset.forName(it) }
                            ?: body.contentType()?.charset(StandardCharsets.UTF_8)
                            ?: StandardCharsets.UTF_8
                        String(bytes, charset)
                    }
                }
            } catch (error: IOException) {
                if (attempt == maxAttempts) throw error
                delay(500L * attempt)
            }
        }
        throw IllegalStateException("Unreachable HTTP retry state")
    }

    private companion object {
        const val MAX_RESPONSE_BYTES = 8 * 1024 * 1024
        const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36"
    }
}

internal fun readBoundedNovelResponse(input: InputStream, limit: Int): ByteArray {
    require(limit > 0)
    val out = ByteArrayOutputStream(minOf(limit, 8192))
    val buffer = ByteArray(8192)
    var total = 0
    while (true) {
        // Read at most one byte beyond the remaining budget, even for unknown/chunked lengths.
        val count = input.read(buffer, 0, minOf(buffer.size.toLong(), limit.toLong() - total + 1).toInt())
        if (count < 0) break
        if (count == 0) continue
        if (count > limit - total) throw LegadoSourceException("RESPONSE_LIMIT", "小说响应正文超过大小限制")
        out.write(buffer, 0, count)
        total += count
    }
    return out.toByteArray()
}

class LegadoSourceException(
    val stage: String,
    message: String
) : IllegalStateException(stage + ": " + message)

private sealed interface LegadoRuleDocument {
    data class Html(val element: Element) : LegadoRuleDocument
    data class Json(val element: JsonElement) : LegadoRuleDocument
}

private data class LegadoSearchRequest(
    val url: String,
    val method: String,
    val body: String?,
    val headers: Map<String, String>,
    val charsetName: String?,
    val contentType: String?
)

private data class LegadoSourceConfig(
    val root: JsonObject,
    val baseUrl: String,
    val rawSearchUrl: String,
    val headers: Map<String, String>
) {
    fun searchRequest(keyword: String, page: Int): LegadoSearchRequest {
        require(rawSearchUrl.isNotBlank()) { "CONFIG: 缺少 searchUrl" }
        if (rawSearchUrl.contains("@js:", true) || rawSearchUrl.contains("<js>", true) ||
            rawSearchUrl.contains("webView", true) || rawSearchUrl.contains("webJs", true)
        ) {
            throw LegadoSourceException(
                "UNSUPPORTED_RULE", "搜索地址依赖 JavaScript / WebView；当前版本不会执行导入脚本"
            )
        }

        val optionsMarker = Regex(",\\s*\\{").find(rawSearchUrl)
        val optionsStart = optionsMarker?.range?.first
        val urlPart = if (optionsStart != null) rawSearchUrl.substring(0, optionsStart) else rawSearchUrl
        val options = if (optionsStart != null) {
            runCatching {
                Json.parseToJsonElement(rawSearchUrl.substring(optionsStart + 1)) as? JsonObject
                    ?: throw IllegalArgumentException("搜索请求选项必须是 JSON 对象")
            }.getOrElse {
                throw LegadoSourceException("CONFIG", "searchUrl 请求选项无法解析")
            }
        } else JsonObject(emptyMap())

        val postPrefix = urlPart.startsWith("@post:", true)
        val method = options.string("method").ifBlank { if (postPrefix) "POST" else "GET" }.uppercase()
        require(method == "GET" || method == "POST") {
            "UNSUPPORTED_RULE: 只支持 GET / POST 搜索请求"
        }
        val charsetName = options.string("charset").ifBlank { null }
        val charset = runCatching { Charset.forName(charsetName ?: "UTF-8") }.getOrElse {
            throw LegadoSourceException("CONFIG", "searchUrl 指定了无效字符集")
        }
        val urlTemplate = urlPart.removePrefixIgnoreCase("@get:").removePrefixIgnoreCase("@post:")
        val expandedUrl = urlTemplate
            .replace("{{key}}", URLEncoder.encode(keyword, charset.name()), ignoreCase = true)
            .replace("{{page}}", page.toString(), ignoreCase = true)
            .replace("{{baseUrl}}", baseUrl, ignoreCase = true)

        val requestHeaders = headers.toMutableMap()
        (options["headers"] as? JsonObject)?.forEach { (name, value) ->
            val text = (value as? JsonPrimitive)?.contentOrNull.orEmpty()
            if (name.isNotBlank() && text.isNotBlank()) requestHeaders[name] = text
        }
        val contentType = options.string("contentType")
            .ifBlank { requestHeaders.entries.firstOrNull { it.key.equals("Content-Type", true) }?.value.orEmpty() }
            .ifBlank {
                if (method == "POST") "application/x-www-form-urlencoded; charset=" + charset.name()
                else ""
            }
        val bodyTemplate = options.string("body")
        val body = if (method == "POST") {
            if (bodyTemplate.isBlank()) {
                throw LegadoSourceException("UNSUPPORTED_RULE", "POST 搜索必须提供静态 body 模板；动态 JavaScript body 不执行")
            }
            val bodyKeyword = if (contentType.contains("json", true)) {
                JsonPrimitive(keyword).toString().let { it.substring(1, it.length - 1) }
            } else URLEncoder.encode(keyword, charset.name())
            bodyTemplate
                .replace("{{key}}", bodyKeyword, ignoreCase = true)
                .replace("{{page}}", page.toString(), ignoreCase = true)
                .replace("{{baseUrl}}", baseUrl, ignoreCase = true)
        } else {
            require(bodyTemplate.isBlank()) { "GET 搜索不能携带 POST body 模板" }
            null
        }
        return LegadoSearchRequest(
            url = resolve(expandedUrl), method = method, body = body,
            headers = requestHeaders, charsetName = charsetName,
            contentType = contentType.takeIf { it.isNotBlank() }
        )
    }

    private fun JsonObject.string(name: String): String =
        (this[name] as? JsonPrimitive)?.contentOrNull.orEmpty()

    fun responseCharsetName(): String? {
        val optionsMarker = Regex(",\\s*\\{").find(rawSearchUrl) ?: return null
        val options = runCatching {
            Json.parseToJsonElement(rawSearchUrl.substring(optionsMarker.range.first + 1)) as? JsonObject
        }.getOrNull() ?: return null
        return options.string("charset").ifBlank { null }
    }

    fun resolve(value: String, relativeTo: String = baseUrl): String {
        val input = value.trim()
        if (input.isBlank()) throw LegadoSourceException("URL", "URL 不能为空")
        val resolved = relativeTo.toHttpUrlOrNull()?.resolve(input)
            ?: throw LegadoSourceException("URL", "无法解析或不允许的来源链接")
        if (resolved.username.isNotEmpty() || resolved.password.isNotEmpty()) {
            throw LegadoSourceException("URL", "来源链接不得携带 URL 用户凭据")
        }
        return resolved.toString()
    }

    fun resolveOrNull(value: String, relativeTo: String = baseUrl): String? =
        value.takeIf { it.isNotBlank() }?.let { resolve(it, relativeTo) }

    private fun String.removePrefixIgnoreCase(prefix: String): String =
        if (startsWith(prefix, ignoreCase = true)) substring(prefix.length) else this

    companion object {
        fun parse(source: SourceDescriptor): LegadoSourceConfig {
            val root = runCatching {
                Json.parseToJsonElement(source.rawConfiguration) as? JsonObject
                    ?: throw IllegalArgumentException("来源配置必须是 JSON 对象")
            }.getOrElse {
                throw LegadoSourceException("CONFIG", "书源 JSON 无法解析")
            }
            val baseUrl = root.stringValue("bookSourceUrl").ifBlank { source.baseUrl }
            require(baseUrl.startsWith("https://") || baseUrl.startsWith("http://")) {
                "CONFIG: bookSourceUrl 必须是 HTTP(S) 地址"
            }

            val headerMap = when (val header = root["header"]) {
                is JsonObject -> header.mapNotNull { (key, value) ->
                    val text = (value as? JsonPrimitive)?.contentOrNull
                    if (text.isNullOrBlank()) null else key to text
                }.toMap()
                is JsonPrimitive -> {
                    val text = header.contentOrNull.orEmpty()
                    if (text.startsWith("{")) {
                        runCatching {
                            val objectValue = Json.parseToJsonElement(text) as JsonObject
                            objectValue.mapNotNull { (key, value) ->
                                val item = (value as? JsonPrimitive)?.contentOrNull
                                if (item.isNullOrBlank()) null else key to item
                            }.toMap()
                        }.getOrDefault(emptyMap())
                    } else emptyMap()
                }
                else -> emptyMap()
            }

            return LegadoSourceConfig(
                root = root,
                baseUrl = baseUrl,
                rawSearchUrl = root.stringValue("searchUrl"),
                headers = headerMap
            )
        }

        private fun JsonObject.stringValue(name: String): String =
            (this[name] as? JsonPrimitive)?.contentOrNull.orEmpty()
    }
}

internal object LegadoCssRuleEvaluator {

    fun selectElements(context: Element, rule: String): List<Element> {
        require(rule.isNotBlank()) { "CSS 规则不能为空" }
        return evaluateElements(context, rule)
    }

    fun values(context: Element, rule: String): List<String> {
        if (rule.isBlank()) return emptyList()
        return evaluateValues(context, rule)
    }

    fun value(context: Element, rule: String): String =
        values(context, rule).joinToString("\n")

    private fun evaluateElements(context: Element, rule: String): List<Element> {
        val (operator, parts) = splitFirstJoin(rule)
        if (operator == null) {
            val expression = splitRegex(rule).first
            if (LegadoStaticXPath.isXPath(expression)) return LegadoStaticXPath.elements(context, expression)
            return selectChain(context, expression)
        }
        val left = evaluateElements(context, parts[0])
        if (operator == "||" && left.isNotEmpty()) return left
        val right = evaluateElements(context, parts[1])
        return when (operator) {
            "||" -> right
            "&&" -> left + right
            "%%" -> interleave(listOf(left, right))
            else -> left
        }
    }

    private fun evaluateValues(context: Element, rule: String): List<String> {
        val (operator, parts) = splitFirstJoin(rule)
        if (operator == null) {
            val (expression, regex) = splitRegex(rule)
            if (LegadoStaticXPath.isXPath(expression)) {
                return LegadoStaticXPath.values(context, expression)
                    .map { applyRegex(it, regex) }.filter(String::isNotBlank)
            }
            val property = splitProperty(expression)
            return selectChain(context, property.first)
                .map { extract(it, property.second) }
                .filter(String::isNotBlank)
                .map { applyRegex(it, regex) }
                .filter(String::isNotBlank)
        }
        val left = evaluateValues(context, parts[0])
        if (operator == "||" && left.isNotEmpty()) return left
        val right = evaluateValues(context, parts[1])
        return when (operator) {
            "||" -> right
            "&&" -> left + right
            "%%" -> interleave(listOf(left, right))
            else -> left
        }
    }

    private fun splitFirstJoin(rule: String): Pair<String?, List<String>> {
        val regexStart = rule.indexOf("##").let { if (it < 0) rule.length else it }
        val candidates = listOf("&&", "||", "%%")
            .mapNotNull { operator ->
                val index = rule.indexOf(operator)
                if (index >= 0 && index < regexStart) index to operator else null
            }
            .sortedBy { it.first }
        val first = candidates.firstOrNull() ?: return null to listOf(rule.trim())
        val index = first.first
        val operator = first.second
        val left = rule.substring(0, index).trim()
        val right = rule.substring(index + operator.length).trim()
        if (left.isEmpty() || right.isEmpty()) return null to listOf(rule.trim())
        return operator to listOf(left, right)
    }

    private fun splitRegex(rule: String): Pair<String, Pair<Regex, String>?> {
        val index = rule.indexOf("##")
        if (index < 0) return rule.trim() to null
        val expression = rule.substring(0, index).trim()
        val tail = rule.substring(index + 2)
        val parts = tail.split("##", limit = 2)
        val pattern = parts.firstOrNull().orEmpty()
        val replacement = parts.getOrNull(1).orEmpty()
            .removeSuffix("###")
            .removeSuffix("##")
        val regex = runCatching { Regex(pattern) }.getOrElse {
            throw LegadoSourceException("REGEX", "正则规则无法编译：" + it.message.orEmpty())
        }
        return expression to (regex to replacement)
    }

    private fun applyRegex(value: String, regex: Pair<Regex, String>?): String {
        if (regex == null) return value
        return runCatching { regex.first.replace(value, regex.second) }
            .getOrElse { throw LegadoSourceException("REGEX", "正则替换失败：" + it.message.orEmpty()) }
    }

    private fun splitProperty(expression: String): Pair<String, String> {
        val cleaned = expression.trim()
        if (cleaned.startsWith("@css:", ignoreCase = true)) {
            val cssExpression = cleaned.substring(5)
            val at = cssExpression.lastIndexOf('@')
            return if (at < 0) cssExpression.trim() to "text"
            else cssExpression.substring(0, at).trim() to cssExpression.substring(at + 1).trim()
        }

        val segments = cleaned.split("@").map(String::trim).filter(String::isNotEmpty)
        if (segments.isEmpty()) return "" to "text"
        val last = segments.last()
        val property = normalizeProperty(last)
        return if (property != null) {
            segments.dropLast(1).joinToString("@") to property
        } else {
            cleaned to "text"
        }
    }

    private fun selectChain(context: Element, expression: String): List<Element> {
        val cleaned = expression.trim()
        if (cleaned.isBlank()) return listOf(context)

        if (cleaned.startsWith("@xpath:", true) || cleaned.startsWith("//") ||
            cleaned.startsWith("@json:", true) || cleaned.startsWith("$.", true) ||
            cleaned.startsWith("$..", true) || cleaned.startsWith("@js:", true) ||
            cleaned.startsWith("<js>", true) || cleaned.contains("@js:", true) ||
            cleaned.contains("<js>", true) || cleaned.contains("@xpath:", true) ||
            cleaned.contains("@json:", true)
        ) {
            val family = when {
                cleaned.startsWith("@xpath:", true) || cleaned.startsWith("//") ||
                    cleaned.contains("@xpath:", true) -> "XPath"
                cleaned.startsWith("@json:", true) || cleaned.startsWith("$.") ||
                    cleaned.startsWith("$..") || cleaned.contains("@json:", true) -> "JSONPath"
                else -> "JavaScript"
            }
            throw LegadoSourceException(
                "UNSUPPORTED_RULE",
                "当前首版不执行 " + family + " 规则；原始配置已保留"
            )
        }

        if (cleaned.startsWith("@css:", true)) {
            val (selector, _) = splitProperty(cleaned)
            if (selector.isBlank()) return listOf(context)
            return selectCss(context, selector)
        }

        val segments = cleaned.split("@").map(String::trim).filter(String::isNotEmpty)
        var current = listOf(context)
        for (segment in segments) {
            if (normalizeProperty(segment) != null) break
            if (segment.equals("children", true)) {
                current = current.flatMap { it.children().toList() }
                continue
            }
            if (segment.startsWith("@xpath:", true) || segment.startsWith("@json:", true) ||
                segment.startsWith("@js:", true)
            ) {
                throw LegadoSourceException("UNSUPPORTED_RULE", "来源规则包含未支持的执行类型")
            }
            current = current.flatMap { parent ->
                selectSingle(parent, segment)
            }
        }
        return current
    }

    private fun selectSingle(parent: Element, rawSelector: String): List<Element> {
        val selector = rawSelector.trim()
        if (selector.isBlank()) return listOf(parent)
        val (css, indexSpec, exclude) = normalizeSelector(selector)
        val selected = runCatching { parent.select(css).toList() }.getOrElse {
            throw LegadoSourceException("CSS", "CSS 选择器无效：" + css + "；" + it.message.orEmpty())
        }
        return applyIndex(selected, indexSpec, exclude)
    }

    private fun selectCss(context: Element, selector: String): List<Element> =
        runCatching { context.select(selector).toList() }.getOrElse {
            throw LegadoSourceException("CSS", "CSS 选择器无效：" + selector + "；" + it.message.orEmpty())
        }

    private fun normalizeSelector(raw: String): Triple<String, String?, Boolean> {
        var value = raw.trim()
        var exclude = false
        var indexSpec: String? = null

        val exclusion = Regex("^(.*)!(-?\\d+)$").matchEntire(value)
        if (exclusion != null) {
            value = exclusion.groupValues[1].trim()
            indexSpec = exclusion.groupValues[2]
            exclude = true
        }

        if (value.startsWith("class.", true)) {
            var classes = value.substringAfter('.').trim()
            val index = Regex("^(.*)\\.(-?\\d+(?::-?\\d+(?::-?\\d+)?)?)$").matchEntire(classes)
            if (index != null) {
                classes = index.groupValues[1].trim()
                if (indexSpec == null) indexSpec = index.groupValues[2]
            }
            val css = classes.split(Regex("\\s+"))
                .filter(String::isNotBlank)
                .joinToString("") { "." + it }
            return Triple(css.ifBlank { "*" }, indexSpec, exclude)
        }

        if (value.startsWith("tag.", true)) {
            var tag = value.substringAfter('.').trim()
            val index = Regex("^([A-Za-z][A-Za-z0-9:_-]*)(?:\\.(-?\\d+(?::-?\\d+(?::-?\\d+)?)?))?$")
                .matchEntire(tag)
            if (index != null) {
                tag = index.groupValues[1]
                if (index.groupValues[2].isNotBlank() && indexSpec == null) {
                    indexSpec = index.groupValues[2]
                }
            }
            return Triple(tag.ifBlank { "*" }, indexSpec, exclude)
        }

        if (value.startsWith("id.", true)) {
            var id = value.substringAfter('.').trim()
            val index = Regex("^(.*)\\.(-?\\d+(?::-?\\d+(?::-?\\d+)?)?)$").matchEntire(id)
            if (index != null) {
                id = index.groupValues[1].trim()
                if (indexSpec == null) indexSpec = index.groupValues[2]
            }
            return Triple("#" + id, indexSpec, exclude)
        }

        val genericIndex = Regex("^(.*)!(-?\\d+(?::-?\\d+(?::-?\\d+)?)?)$").matchEntire(value)
        if (genericIndex != null) {
            value = genericIndex.groupValues[1].trim()
            indexSpec = genericIndex.groupValues[2]
            exclude = true
        }
        return Triple(value, indexSpec, exclude)
    }

    private fun applyIndex(
        items: List<Element>,
        indexSpec: String?,
        exclude: Boolean
    ): List<Element> {
        if (indexSpec.isNullOrBlank()) return items
        val indices = parseIndices(items.size, indexSpec)
        return if (exclude) items.filterIndexed { index, _ -> index !in indices }
        else indices.mapNotNull(items::getOrNull)
    }

    private fun parseIndices(size: Int, spec: String): List<Int> {
        if (!spec.contains(':')) {
            val index = spec.toIntOrNull() ?: return emptyList()
            val normalized = if (index < 0) size + index else index
            return listOf(normalized).filter { it in 0 until size }
        }
        val parts = spec.split(':')
        val startRaw = parts.getOrNull(0)?.toIntOrNull() ?: 0
        val endRaw = parts.getOrNull(1)?.toIntOrNull() ?: (size - 1)
        val step = parts.getOrNull(2)?.toIntOrNull()?.takeIf { it != 0 } ?: 1
        val start = if (startRaw < 0) size + startRaw else startRaw
        val end = if (endRaw < 0) size + endRaw else endRaw
        val range = if (step > 0) start..end else start downTo end
        return range.filter { it in 0 until size }
    }

    private fun normalizeProperty(value: String): String? {
        val property = value.lowercase()
        return when (property) {
            "text", "textnodes", "owntext", "html", "all",
            "href", "src", "title", "alt", "value" -> property
            else -> null
        }
    }

    private fun extract(element: Element, property: String): String =
        when (property.lowercase()) {
            "", "text" -> formattedText(element)
            "all" -> element.outerHtml()
            "textnodes" -> element.textNodes()
                .map { it.text().trim() }
                .filter(String::isNotBlank)
                .joinToString("\n")
            "owntext" -> element.ownText()
            "html" -> formattedText(element)
            "href" -> element.absUrl("href").ifBlank { element.attr("href") }
            "src" -> element.absUrl("src").ifBlank { element.attr("src") }
            "title", "alt", "value" -> element.attr(property)
            else -> element.attr(property)
        }.trim()

    private fun formattedText(element: Element): String {
        val clone = element.clone()
        clone.select("script, style, noscript").remove()
        clone.select("br").forEach { it.before(TextNode("\n")) }
        clone.select("p, div, li, section, article, h1, h2, h3, h4, h5, h6, blockquote, pre, tr")
            .forEach { it.appendText("\n") }
        return clone.wholeText()
    }

    private fun <T> interleave(groups: List<List<T>>): List<T> {
        if (groups.isEmpty()) return emptyList()
        val output = mutableListOf<T>()
        val maxSize = groups.maxOfOrNull { it.size } ?: 0
        for (index in 0 until maxSize) {
            groups.forEach { group ->
                group.getOrNull(index)?.let(output::add)
            }
        }
        return output
    }
}
