package io.github.hgwdwi.tsubakireader.next.source

import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode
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

    private companion object {
        const val MAX_TOC_PAGES = 20
        const val MAX_CONTENT_PAGES = 20
    }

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
                    detailUrl = config.resolve(bookUrl.lineSequence().first()),
                    coverUrl = config.resolveOrNull(
                        LegadoCssRuleEvaluator.value(row, rules.string("coverUrl")).lineSequence().first()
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

        val toc = LegadoCssRuleEvaluator.value(document, rules.string("tocUrl")).lineSequence().first()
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
        val rules = config.ruleObject("ruleToc")
        val listRule = rules.requiredString("chapterList", "ruleToc.chapterList")
        val chapterNameRule = rules.string("chapterName")
        val chapterUrlRule = rules.string("chapterUrl")
        val nextTocRule = rules.string("nextTocUrl")
        var pageUrl = config.resolve(detail.chapterIndexUrl)
        val visitedPages = linkedSetOf<String>()
        val chapters = mutableListOf<NovelChapter>()

        repeat(MAX_TOC_PAGES) {
            if (!visitedPages.add(pageUrl)) return chapters.distinctBy { it.url }
            val document = Jsoup.parse(transport.get(pageUrl, config.headers), pageUrl)
            val rows = LegadoCssRuleEvaluator.selectElements(document, listRule)
            val pageChapters = rows.mapNotNull { row ->
                val title = LegadoCssRuleEvaluator.value(row, chapterNameRule)
                val url = LegadoCssRuleEvaluator.value(row, chapterUrlRule).lineSequence().first()
                if (title.isBlank() || url.isBlank()) null
                else NovelChapter(
                    title = title,
                    url = config.resolve(url),
                    order = chapters.size
                )
            }

            if (rows.isNotEmpty() && pageChapters.isEmpty()) {
                throw LegadoSourceException(
                    "TOC_PARSE",
                    "目录候选节点有 " + rows.size + " 个，但未提取到章节标题和链接"
                )
            }
            chapters += pageChapters

            if (nextTocRule.isBlank()) return chapters.distinctBy { it.url }
            val next = LegadoCssRuleEvaluator.value(document, nextTocRule).lineSequence().first()
            if (next.isBlank()) return chapters.distinctBy { it.url }
            val nextUrl = config.resolve(next)
            if (nextUrl in visitedPages) return chapters.distinctBy { it.url }
            pageUrl = nextUrl
        }
        return chapters.distinctBy { it.url }
    }

    override suspend fun loadContent(
        source: SourceDescriptor,
        chapter: NovelChapter
    ): NovelContent {
        val config = LegadoSourceConfig.parse(source)
        val rules = config.ruleObject("ruleContent")
        val contentRule = rules.requiredString("content", "ruleContent.content")
        val visitedPages = linkedSetOf<String>()
        val contentPages = mutableListOf<String>()
        var pageUrl = config.resolve(chapter.url)
        var previousPageUrl: String? = null
        var remainingPageUrl: String? = null

        while (contentPages.size < MAX_CONTENT_PAGES) {
            if (!visitedPages.add(pageUrl)) {
                remainingPageUrl = null
                break
            }
            val document = Jsoup.parse(transport.get(pageUrl, config.headers), pageUrl)
            val pageText = LegadoCssRuleEvaluator.values(document, contentRule)
                .joinToString("\n")
                .let(::normalizeContent)
            require(pageText.isNotBlank()) {
                "CONTENT_PARSE: 正文分页没有提取到文本；请检查 ruleContent.content"
            }
            contentPages += pageText

            if (contentPages.size == 1) {
                val previous = LegadoCssRuleEvaluator.value(
                    document,
                    rules.string("preContentUrl")
                ).lineSequence().first()
                previousPageUrl = config.resolveOrNull(previous)
            }

            val next = LegadoCssRuleEvaluator.value(
                document,
                rules.string("nextContentUrl")
            ).lineSequence().first()
            if (next.isBlank()) {
                remainingPageUrl = null
                break
            }
            val resolvedNext = config.resolve(next)
            if (resolvedNext in visitedPages) {
                remainingPageUrl = null
                break
            }
            remainingPageUrl = resolvedNext
            pageUrl = resolvedNext
        }

        val truncated = contentPages.size == MAX_CONTENT_PAGES && remainingPageUrl != null
        return NovelContent(
            title = chapter.title,
            text = contentPages.joinToString("\n\n"),
            nextPageUrl = remainingPageUrl,
            previousPageUrl = previousPageUrl,
            pagesLoaded = contentPages.size,
            isTruncated = truncated
        )
    }

    private fun normalizeContent(value: String): String {
        val plain = if (Regex("</?[A-Za-z][^>]*>").containsMatchIn(value)) {
            Jsoup.parse(value).text()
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
        if (rawSearchUrl.startsWith("@post:", ignoreCase = true) ||
            (rawSearchUrl.contains("\"method\"", ignoreCase = true) &&
                rawSearchUrl.contains("POST", ignoreCase = true))
        ) {
            throw LegadoSourceException(
                "UNSUPPORTED_RULE",
                "当前版本暂不执行 POST 搜索规则；来源配置已保留，可在后续适配"
            )
        }
        if (rawSearchUrl.startsWith("@js:", ignoreCase = true) ||
            rawSearchUrl.contains("<js>", ignoreCase = true)
        ) {
            throw LegadoSourceException(
                "UNSUPPORTED_RULE",
                "搜索地址依赖 JavaScript；当前首版不会执行导入脚本"
            )
        }
        if (rawSearchUrl.contains("webView", ignoreCase = true) ||
            rawSearchUrl.contains("webJs", ignoreCase = true)
        ) {
            throw LegadoSourceException(
                "UNSUPPORTED_RULE",
                "搜索地址依赖 WebView / WebJS；当前首版不执行网页脚本"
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
            val resolved = URI(baseUrl).resolve(input)
            require(
                (resolved.scheme.equals("http", true) || resolved.scheme.equals("https", true)) &&
                    !resolved.host.isNullOrBlank()
            ) { "仅允许 HTTP(S) 来源链接" }
            resolved.toString()
        }.getOrElse {
            throw LegadoSourceException("URL", "无法解析或不允许的来源链接")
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
