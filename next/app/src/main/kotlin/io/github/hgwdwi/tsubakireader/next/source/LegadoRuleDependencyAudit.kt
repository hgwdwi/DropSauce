package io.github.hgwdwi.tsubakireader.next.source

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Static inventory. Never executes imported rule code or includes raw rule values in logs. */
internal object LegadoRuleDependencyAudit {
    enum class Stage { SESSION, SEARCH, DETAIL, TOC, CONTENT }
    enum class Feature { SCRIPT, XPATH, JSON_PATH, DYNAMIC_TEMPLATE, WEBVIEW, POST, SESSION_CONFIG, UNSUPPORTED_HOOK }

    data class Finding(val stage: Stage, val field: String, val feature: Feature)

    private val groups = linkedMapOf(
        "ruleSearch" to Stage.SEARCH,
        "ruleBookInfo" to Stage.DETAIL,
        "ruleToc" to Stage.TOC,
        "ruleContent" to Stage.CONTENT,
    )
    private val sessionFields = setOf("loginUrl", "loginUi", "loginCheckJs", "jsLib", "eventListener")
    private val unsupportedHooks = setOf("ruleBookInfo.init", "ruleContent.replaceRegex", "ruleContent.subContent")
    private val safePlaceholders = setOf("key", "page", "baseUrl")

    fun inspect(source: JsonObject): List<Finding> {
        val findings = linkedSetOf<Finding>()
        fun audit(stage: Stage, field: String, value: String) {
            if (value.isBlank()) return
            fun add(feature: Feature) { findings += Finding(stage, field, feature) }
            if (field in sessionFields) add(Feature.SESSION_CONFIG)
            if (field in unsupportedHooks) add(Feature.UNSUPPORTED_HOOK)
            if (value.contains("@js:", true) || value.contains("<js>", true) ||
                field in setOf("loginCheckJs", "jsLib", "eventListener")) add(Feature.SCRIPT)
            if (value.contains("@xpath:", true) || value.trimStart().startsWith("//")) add(Feature.XPATH)
            if (LegadoJsonRuleEvaluator.isJsonRule(value) || value.contains("@json:", true)) add(Feature.JSON_PATH)
            if (value.contains("webView", true) || value.contains("webJs", true)) add(Feature.WEBVIEW)
            if (value.startsWith("@post:", true) ||
                Regex("\"method\"\\s*:\\s*\"POST\"", RegexOption.IGNORE_CASE).containsMatchIn(value)) add(Feature.POST)
            if (LegadoTemplatePattern.placeholders.findAll(value).any {
                    val key = it.groupValues[1].trim()
                    key !in safePlaceholders && !Regex("^\\$\\.\\.?[A-Za-z0-9_-]+$").matches(key)
                }) add(Feature.DYNAMIC_TEMPLATE)
        }
        fun primitive(value: kotlinx.serialization.json.JsonElement?): String =
            (value as? JsonPrimitive)?.contentOrNull.orEmpty()
        sessionFields.sorted().forEach { audit(Stage.SESSION, it, primitive(source[it])) }
        if (primitive(source["enabledCookieJar"]).equals("true", true))
            findings += Finding(Stage.SESSION, "enabledCookieJar", Feature.SESSION_CONFIG)
        audit(Stage.SEARCH, "searchUrl", primitive(source["searchUrl"]))
        groups.forEach { (group, stage) ->
            (source[group] as? JsonObject)?.entries?.sortedBy { it.key }?.forEach { (field, value) ->
                // Keep field names bounded and safe for the evidence log, including imported unknown keys.
                if (field.matches(Regex("[A-Za-z][A-Za-z0-9_]{0,63}")))
                    audit(stage, "$group.$field", primitive(value))
            }
        }
        return findings.toList()
    }

    fun summary(source: JsonObject): String = inspect(source)
        .groupBy { it.stage }
        .entries.joinToString(";") { (stage, findings) ->
            stage.name + "=" + findings.joinToString(",") { it.field + ":" + it.feature.name }
        }.ifBlank { "NO_DETECTED_DEPENDENCIES" }
}
