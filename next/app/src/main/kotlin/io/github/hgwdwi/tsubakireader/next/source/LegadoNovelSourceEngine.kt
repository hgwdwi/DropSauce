package io.github.hgwdwi.tsubakireader.next.source

import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * First-pass Legado engine for common HTTP GET + CSS-selector sources.
 * Imported JavaScript is never executed. XPath, JSONPath, POST templates and anti-bot flows
 * are reported as unsupported rather than silently guessed.
 */
class LegadoNovelSourceEngine(
    private val transport: LegadoHtmlTransport = OkHttpLegadoHtmlTransport()
) : NovelSourceEngine {

    override val engineId: String = "legado-css"

    override suspend fun test(source: SourceDescriptor): SourceTestReport {
        val now = System.currentTimeMillis()
        return runCatching {
            val config = LegadoSourceConfig.parse(source)
            val html = transport.get(config.baseUrl, config.headers)
            require(html.isNotBlank()) { "来源首页返回空内容" }
            SourceTestReport(
                sourceId = source.id,
                family = SourceFamily.NOVEL,
                verification = SourceVerification.CONNECTIVITY_PASSED,
                stage = "BASE_URL",
                checkedAtEpochMs = now,
                safeMessage = "首页连通；尚未验证搜索、目录和正文"
            )
        }.getOrElse { error ->
            SourceTestReport(
                sourceId = source.id,
                family = SourceFamily.NOVEL,
                verification = SourceVerification.FAILED,
                stage = "BASE_URL",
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
        val url = config.searchUrl(request.keyword, request.page)
        val html = transport.get(url, config.headers)
        val document = Jsoup.parse(html, url)
        val rules = config.ruleObject("ruleSearch")
        val listRule = rules.requiredString("bookList", "ruleSearch.bookList")
        val rows = LegadoCssRuleEvaluator.selectElements(document, listRule)

        val results = rows.mapNotNull { row ->
            val title = LegadoCssRuleEvaluator.value(row, rules.string("name"))
            val bookUrl = LegadoCssRuleEvaluator.value(row, rules.string("bookUrl"))
            if (title.isBlank() || bookUrl.isBlank()) {
                null
            } else {
                NovelSearchHit(
                    sourceId = source.id,
                    title = title,
                    author = LegadoCssRuleEvaluator.value(row, rules.string("author")).ifBlank { null },
                    detailUrl = config.resolve(bookUrl),
                    coverUrl = config.resolveOrNull(
                        LegadoCssRuleEvaluator.value(row, rules.string("coverUrl"))
                    ),
                    latestChapter = LegadoCssRuleEvaluator.value(row, rules.string("lastChapter"))
                        .ifBlank { null }
                )
            }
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
        val document = Jsoup.parse(transport.get(absoluteUrl, config.headers), absoluteUrl)
        val rules = config.ruleObject("ruleBookInfo")

        val title = LegadoCssRuleEvaluator.value(document, rules.string("name"))
            .ifBlank { document.selectFirst("h1")?.text().orEmpty() }
        require(title.isNotBlank()) {
            "DETAIL_PARSE: 无法提取书名；请检查 ruleBookInfo.name"
        }

        val toc = LegadoCssRuleEvaluator.value(document, rules.string("tocUrl"))
        return NovelDetail(
            sourceId = source.id,
            title = title,
            author = LegadoCssRuleEvaluator.value(document, rules.string("author")).ifBlank { null },
            description = LegadoCssRuleEvaluator.value(document, rules.string("intro")).ifBlank { null },
            coverUrl = config.resolveOrNull(
                LegadoCssRuleEvaluator.value(document, rules.string("coverUrl"))
            ),
            chapterIndexUrl = config.resolve(toc.ifBlank { detailUrl })
        )
    }

    override suspend fun loadChapters(
        source: SourceDescriptor,
        detail: NovelDetail
    ): List<NovelChapter> {
        val config = LegadoSourceConfig.parse(source)
        val tocUrl = config.resolve(detail.chapterIndexUrl)
        val document = Jsoup.parse(transport.get(tocUrl, config.headers), tocUrl)
        val rules = config.ruleObject("ruleToc")
        val listRule = rules.requiredString("chapterList", "ruleToc.chapterList")
        val rows = LegadoCssRuleEvaluator.selectElements(document, listRule)

        val chapters = rows.mapIndexedNotNull { index, row ->
            val title = LegadoCssRuleEvaluator.value(row, rules.string("chapterName"))
            val url = LegadoCssRuleEvaluator.value(row, rules.string("chapterUrl"))
            if (title.isBlank() || url.isBlank()) null
            else NovelChapter(title = title, url = config.resolve(url), order = index)
        }

        if (rows.isNotEmpty() && chapters.isEmpty()) {
            throw LegadoSourceException(
                "TOC_PARSE",
                "目录候选节点有 " + rows.size + " 个，但未提取到章节标题和链接"
            )
        }
        return chapters
    }

    override suspend fun loadContent(
        source: SourceDescriptor,
        chapter: NovelChapter
    ): NovelContent {
        val config = LegadoSourceConfig.parse(source)
        val chapterUrl = config.resolve(chapter.url)
        val document = Jsoup.parse(transport.get(chapterUrl, config.headers), chapterUrl)
        val rules = config.ruleObject("ruleContent")
        val contentRule = rules.requiredString("content", "ruleContent.content")
        val text = LegadoCssRuleEvaluator.values(document, contentRule)
            .joinToString("\n")
            .let(::normalizeContent)

        require(text.isNotBlank()) {
            "CONTENT_PARSE: 正文规则没有提取到文本；请检查 ruleContent.content"
        }

        val next = LegadoCssRuleEvaluator.value(document, rules.string("nextContentUrl"))
        val previous = LegadoCssRuleEvaluator.value(document, rules.string("preContentUrl"))
        return NovelContent(
            title = chapter.title,
            text = text,
            nextChapterUrl = config.resolveOrNull(next),
            previousChapterUrl = config.resolveOrNull(previous)
        )
    }

    private fun normalizeContent(value: String): String =
        value.replace('\u00a0', ' ')
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")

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
}

class OkHttpLegadoHtmlTransport(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
) : LegadoHtmlTransport {

    override suspend fun get(url: String, headers: Map<String, String>): String =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(url)
                .apply {
                    headers.forEach { (name, value) ->
                        if (name.isNotBlank() && value.isNotBlank()) {
                            header(name, value)
                        }
                    }
                    if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
                        header("User-Agent", DEFAULT_USER_AGENT)
                    }
                }
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw LegadoSourceException(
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

class LegadoSourceException(
    val stage: String,
    message: String
) : IllegalStateException(stage + ": " + message)

private data class LegadoSourceConfig(
    val root: JsonObject,
    val baseUrl: String,
    val rawSearchUrl: String,
    val headers: Map<String, String>
) {
    fun searchUrl(keyword: String, page: Int): String {
        require(rawSearchUrl.isNotBlank()) { "CONFIG: 缺少 searchUrl" }
        if (rawSearchUrl.startsWith("@post:", ignoreCase = true)) {
            throw LegadoSourceException(
                "UNSUPPORTED_RULE",
                "当前版本暂不执行 POST 搜索规则；来源配置已保留，可在后续适配"
            )
        }
        val template = rawSearchUrl.removePrefixIgnoreCase("@get:")
        val encodedKeyword = URLEncoder.encode(keyword, StandardCharsets.UTF_8.name())
        val expanded = template
            .replace("{{key}}", encodedKeyword, ignoreCase = true)
            .replace("{{page}}", page.toString(), ignoreCase = true)
            .replace("{{baseUrl}}", baseUrl, ignoreCase = true)
        return resolve(expanded)
    }

    fun resolve(value: String): String {
        val input = value.trim()
        require(input.isNotBlank()) { "URL 不能为空" }
        return runCatching {
            URI(baseUrl).resolve(input).toString()
        }.getOrElse {
            throw LegadoSourceException("URL", "无法解析来源链接")
        }
    }

    fun resolveOrNull(value: String): String? =
        value.takeIf { it.isNotBlank() }?.let(::resolve)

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

private object LegadoCssRuleEvaluator {

    fun selectElements(context: Element, rule: String): List<Element> {
        require(rule.isNotBlank()) { "CSS 规则不能为空" }
        val errors = mutableListOf<String>()
        for (candidate in rule.split("||").map(String::trim).filter(String::isNotEmpty)) {
            try {
                if (candidate.startsWith("@xpath:", true) ||
                    candidate.startsWith("@json:", true) ||
                    candidate.startsWith("@js:", true)
                ) {
                    throw LegadoSourceException(
                        "UNSUPPORTED_RULE",
                        "当前首版只执行 CSS 规则；XPath / JSONPath / JavaScript 不会被执行"
                    )
                }
                val selector = candidate.removePrefixIgnoreCase("@css:").substringBeforeLastRuleProperty()
                val selected = selectChain(context, selector)
                if (selected.isNotEmpty()) return selected
            } catch (error: Exception) {
                errors += (error.message ?: "selector error")
            }
        }
        if (errors.isNotEmpty() && errors.size == rule.split("||").size) {
            throw LegadoSourceException("RULE", "CSS 规则解析失败：" + errors.first())
        }
        return emptyList()
    }

    fun values(context: Element, rule: String): List<String> {
        val output = mutableListOf<String>()
        for (candidate in rule.split("||").map(String::trim).filter(String::isNotEmpty)) {
            if (candidate.startsWith("@xpath:", true) ||
                candidate.startsWith("@json:", true) ||
                candidate.startsWith("@js:", true)
            ) {
                throw LegadoSourceException(
                    "UNSUPPORTED_RULE",
                    "当前首版只执行 CSS 规则；XPath / JSONPath / JavaScript 不会被执行"
                )
            }
            val (selector, property) = splitSelectorAndProperty(candidate)
            val nodes = selectChain(context, selector.removePrefixIgnoreCase("@css:"))
            val values = nodes.map { extract(it, property) }.filter(String::isNotBlank)
            if (values.isNotEmpty()) {
                output += values
                break
            }
        }
        return output
    }

    fun value(context: Element, rule: String): String =
        values(context, rule).firstOrNull().orEmpty()

    private fun selectChain(context: Element, selector: String): List<Element> {
        if (selector.isBlank()) return listOf(context)
        var current: List<Element> = listOf(context)
        selector.split("&&").map(String::trim).filter(String::isNotEmpty).forEach { rawPart ->
            val css = normalizeSelector(rawPart)
            current = current.flatMap { parent -> parent.select(css).toList() }
        }
        return current
    }

    private fun extract(element: Element, property: String): String =
        when (property.lowercase()) {
            "", "text", "all" -> element.wholeText().ifBlank { element.text() }
            "html" -> Jsoup.parse(element.html()).text()
            "href" -> element.absUrl("href").ifBlank { element.attr("href") }
            "src" -> element.absUrl("src").ifBlank { element.attr("src") }
            "title", "alt", "value" -> element.attr(property)
            else -> element.attr(property)
        }.trim()

    private fun splitSelectorAndProperty(rule: String): Pair<String, String> {
        val cleaned = rule.removePrefixIgnoreCase("@css:").trim()
        val at = cleaned.lastIndexOf('@')
        if (at < 0) return cleaned to "text"
        return cleaned.substring(0, at).trim() to cleaned.substring(at + 1).trim().ifBlank { "text" }
    }

    private fun String.substringBeforeLastRuleProperty(): String =
        splitSelectorAndProperty(this).first

    private fun normalizeSelector(selector: String): String = when {
        selector.startsWith("class.", ignoreCase = true) -> "." + selector.substringAfter('.')
        selector.startsWith("id.", ignoreCase = true) -> "#" + selector.substringAfter('.')
        else -> selector
    }

    private fun String.removePrefixIgnoreCase(prefix: String): String =
        if (startsWith(prefix, ignoreCase = true)) substring(prefix.length) else this
}
