package io.github.hgwdwi.tsubakireader.next.source

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

enum class LegadoRuleCompatibility {
    BASIC_CSS_GET,
    JSON_GET_POST,
    ADVANCED_RULES_REQUIRED,
    MISSING_CORE_RULES,
    INVALID_BASE_URL,
    NON_TEXT_SOURCE
}

data class LegadoRuleCompatibilityReport(
    val level: LegadoRuleCompatibility,
    val reasons: List<String>
)

/**
 * Static compatibility audit only. It never executes imported source code.
 * JSONPath and static GET/POST templates are supported by the safe native subset;
 * JavaScript, XPath, WebView and dynamic request builders remain unsupported.
 */
object LegadoRuleCompatibilityAnalyzer {

    private val usedFields = mapOf(
        "ruleSearch" to setOf("bookList", "name", "bookUrl", "author", "coverUrl", "lastChapter"),
        "ruleBookInfo" to setOf("name", "author", "intro", "coverUrl", "tocUrl"),
        "ruleToc" to setOf("chapterList", "chapterName", "chapterUrl", "nextTocUrl"),
        "ruleContent" to setOf("content", "nextContentUrl", "preContentUrl")
    )

    private val requiredFields = listOf(
        "searchUrl",
        "ruleSearch.bookList",
        "ruleSearch.name",
        "ruleSearch.bookUrl",
        "ruleToc.chapterList",
        "ruleToc.chapterName",
        "ruleToc.chapterUrl",
        "ruleContent.content"
    )

    fun analyze(source: JsonObject): LegadoRuleCompatibilityReport {
        val sourceType = source.intValue("bookSourceType") ?: 0
        if (sourceType != 0) {
            return report(
                LegadoRuleCompatibility.NON_TEXT_SOURCE,
                "bookSourceType=" + sourceType + "，不是文本小说来源"
            )
        }

        val baseUrl = source.stringValue("bookSourceUrl")
        if (!baseUrl.startsWith("http://", true) && !baseUrl.startsWith("https://", true)) {
            return report(
                LegadoRuleCompatibility.INVALID_BASE_URL,
                "bookSourceUrl 不是 HTTP(S) 地址"
            )
        }

        val searchUrl = source.stringValue("searchUrl")
        val searchBody = searchOptions(searchUrl)?.string("body").orEmpty()
        val carriesKeyword = searchUrl.contains("{{key}}", true) ||
            searchBody.contains("{{key}}", true) ||
            searchUrl.contains("@js:", true) || searchUrl.contains("<js>", true)
        val missing = requiredFields.filter { source.pathString(it).isBlank() }.toMutableList()
        if (searchUrl.isNotBlank() && !carriesKeyword) {
            missing += "searchUrl / POST body 缺少 {{key}} 搜索参数"
        }
        if (missing.isNotEmpty()) {
            return LegadoRuleCompatibilityReport(
                LegadoRuleCompatibility.MISSING_CORE_RULES,
                missing.map { "缺少或不完整：" + it }
            )
        }

        val unsupported = linkedSetOf<String>()
        val extended = linkedSetOf<String>()
        auditValue("searchUrl", searchUrl, unsupported, extended)

        usedFields.forEach { (group, fields) ->
            fields.forEach { field ->
                val value = source.pathString(group + "." + field)
                if (value.isNotBlank()) {
                    auditValue(group + "." + field, value, unsupported, extended)
                }
            }
        }

        return when {
            unsupported.isNotEmpty() -> LegadoRuleCompatibilityReport(
                LegadoRuleCompatibility.ADVANCED_RULES_REQUIRED, unsupported.toList()
            )
            extended.isNotEmpty() -> LegadoRuleCompatibilityReport(
                LegadoRuleCompatibility.JSON_GET_POST, extended.toList()
            )
            else -> LegadoRuleCompatibilityReport(
                LegadoRuleCompatibility.BASIC_CSS_GET,
                listOf("核心搜索、详情、目录和正文规则位于首版 HTTP GET + CSS 子集")
            )
        }
    }

    private fun auditValue(
        path: String,
        value: String,
        unsupported: MutableSet<String>,
        extended: MutableSet<String>
    ) {
        if (value.contains("@js:", true) || value.contains("<js>", true)) {
            unsupported += path + "：依赖 JavaScript，应用不会执行导入脚本"
        }
        if (value.startsWith("@xpath:", true) || value.trimStart().startsWith("//")) {
            unsupported += path + "：依赖 XPath"
        }
        if (value.contains("webView", true) || value.contains("webJs", true)) {
            unsupported += path + "：依赖 WebView / WebJS"
        }
        if (value.contains("@json:", true) || value.trimStart().startsWith("$.") ||
            value.trimStart().startsWith("$..")
        ) {
            if (Regex("\\[\\s*\\?").containsMatchIn(value)) {
                unsupported += path + "：JSONPath filter expression 尚未支持"
            } else {
                extended += path + "：使用原生 JSONPath 子集（无 filter / script）"
            }
        }

        if (value.startsWith("@post:", true) ||
            (value.contains("\\\"method\\\" ", true) && value.contains("POST", true)) ||
            (value.contains("\\\"method\\\":\\\"POST\\\"", true))
        ) {
            val options = searchOptions(value)
            if (options?.string("method").equals("POST", true) && options.string("body").isNotBlank()) {
                extended += path + "：静态 POST body 模板可执行"
            } else {
                unsupported += path + "：POST 请求缺少可静态解析的 body 模板"
            }
        }

        val placeholders = Regex("\\{\\{(.*?)}}").findAll(value).map { it.groupValues[1].trim() }
        val unsupportedPlaceholder = placeholders.firstOrNull {
            it !in setOf("key", "page", "baseUrl") &&
                !Regex("^\\$\\.\\.?[A-Za-z0-9_-]+$").matches(it)
        }
        if (unsupportedPlaceholder != null) {
            unsupported += path + "：包含尚未支持的动态模板 {{ " + unsupportedPlaceholder + " }}"
        }

        searchOptions(value)?.string("charset")?.takeIf { it.isNotBlank() && !it.equals("UTF-8", true) }
            ?.let { extended += path + "：请求/响应使用字符集 " + it }
    }

    private fun searchOptions(value: String): JsonObject? {
        val marker = Regex(",\\s*\\{").find(value) ?: return null
        val json = value.substring(marker.range.first + 1).trim()
        return runCatching { Json.parseToJsonElement(json) as? JsonObject }.getOrNull()
    }

    private fun report(level: LegadoRuleCompatibility, reason: String) =
        LegadoRuleCompatibilityReport(level, listOf(reason))

    private fun JsonObject.pathString(path: String): String {
        val parts = path.split(".")
        var current: JsonObject = this
        parts.forEachIndexed { index, part ->
            val value = current[part] ?: return ""
            if (index == parts.lastIndex) return (value as? JsonPrimitive)?.contentOrNull.orEmpty()
            current = value as? JsonObject ?: return ""
        }
        return ""
    }

    private fun JsonObject.stringValue(name: String): String =
        (this[name] as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun JsonObject.intValue(name: String): Int? =
        (this[name] as? JsonPrimitive)?.intOrNull

    private fun JsonObject.string(name: String): String =
        (this[name] as? JsonPrimitive)?.contentOrNull.orEmpty()
}
