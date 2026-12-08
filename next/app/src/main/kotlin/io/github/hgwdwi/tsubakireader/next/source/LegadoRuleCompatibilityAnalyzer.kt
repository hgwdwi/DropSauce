package io.github.hgwdwi.tsubakireader.next.source

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

enum class LegadoRuleCompatibility {
    BASIC_CSS_GET,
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
 * Audits only the fields used by the first online novel engine.
 * It never executes source code and never labels an imported source as verified.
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

        val missing = requiredFields.filter { source.pathString(it).isBlank() }.toMutableList()
        val searchUrl = source.stringValue("searchUrl")
        if (searchUrl.isNotBlank() &&
            !searchUrl.contains("{{key}}", true) &&
            !searchUrl.startsWith("@js:", true) &&
            !searchUrl.contains("<js>", true)
        ) {
            missing += "searchUrl 缺少 {{key}} 搜索参数"
        }
        if (missing.isNotEmpty()) {
            return LegadoRuleCompatibilityReport(
                LegadoRuleCompatibility.MISSING_CORE_RULES,
                missing.map { "缺少或不完整：" + it }
            )
        }

        val advanced = linkedSetOf<String>()
        auditValue("searchUrl", searchUrl, advanced)

        usedFields.forEach { (group, fields) ->
            fields.forEach { field ->
                val value = source.pathString(group + "." + field)
                if (value.isNotBlank()) {
                    auditValue(group + "." + field, value, advanced)
                }
            }
        }

        return if (advanced.isEmpty()) {
            LegadoRuleCompatibilityReport(
                LegadoRuleCompatibility.BASIC_CSS_GET,
                listOf("核心搜索、详情、目录和正文规则位于首版 HTTP GET + CSS 子集")
            )
        } else {
            LegadoRuleCompatibilityReport(
                LegadoRuleCompatibility.ADVANCED_RULES_REQUIRED,
                advanced.toList()
            )
        }
    }

    private fun auditValue(path: String, value: String, reasons: MutableSet<String>) {
        if (value.contains("@js:", true) || value.contains("<js>", true)) {
            reasons += path + "：依赖 JavaScript，首版不会执行导入脚本"
        }
        if (value.startsWith("@xpath:", true) || value.trimStart().startsWith("//")) {
            reasons += path + "：依赖 XPath"
        }
        if (value.startsWith("@json:", true) ||
            value.trimStart().startsWith("$.") ||
            value.trimStart().startsWith("$..")
        ) {
            reasons += path + "：依赖 JSONPath"
        }
        if (value.startsWith("@post:", true) ||
            (value.contains("\"method\"", true) && value.contains("POST", true))
        ) {
            reasons += path + "：依赖 POST 请求"
        }
        if (Regex("\"webView\"\\s*:\\s*true", RegexOption.IGNORE_CASE).containsMatchIn(value) ||
            value.contains("webJs", true)
        ) {
            reasons += path + "：依赖 WebView / WebJS"
        }

        val placeholders = Regex("\\{\\{(.*?)}}").findAll(value).map { it.groupValues[1].trim() }
        val unsupported = placeholders.firstOrNull {
            it !in setOf("key", "page", "baseUrl")
        }
        if (unsupported != null) {
            reasons += path + "：包含尚未支持的动态模板 {{ " + unsupported + " }}"
        }
    }

    private fun report(
        level: LegadoRuleCompatibility,
        reason: String
    ) = LegadoRuleCompatibilityReport(level, listOf(reason))

    private fun JsonObject.pathString(path: String): String {
        val parts = path.split(".")
        var current: JsonObject = this
        parts.forEachIndexed { index, part ->
            val value = current[part] ?: return ""
            if (index == parts.lastIndex) {
                return (value as? JsonPrimitive)?.contentOrNull.orEmpty()
            }
            current = value as? JsonObject ?: return ""
        }
        return ""
    }

    private fun JsonObject.stringValue(name: String): String =
        (this[name] as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun JsonObject.intValue(name: String): Int? =
        (this[name] as? JsonPrimitive)?.intOrNull
}
