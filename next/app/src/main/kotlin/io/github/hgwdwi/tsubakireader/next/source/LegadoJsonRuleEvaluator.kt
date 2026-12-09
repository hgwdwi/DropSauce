package io.github.hgwdwi.tsubakireader.next.source

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Deliberately small, non-executable JSONPath subset for imported Legado rules.
 * Supports property paths, wildcards, numeric indexes, property unions and recursive descent.
 * It never evaluates JavaScript or JSONPath filter expressions.
 */
internal object LegadoTemplatePattern {
    val placeholders = Regex("""\\{\\{(.*?)\\}\\}""", RegexOption.DOT_MATCHES_ALL)
}

internal object LegadoJsonRuleEvaluator {
    private const val MAX_RESULTS = 10_000
    private sealed interface Step {
        data class Property(val name: String) : Step
        data class Union(val names: List<String>) : Step
        data class Index(val value: Int) : Step
        data class Recursive(val name: String) : Step
        data object Wildcard : Step
    }

    private val template = LegadoTemplatePattern.placeholders

    fun isJsonRule(rule: String): Boolean {
        val value = rule.trim()
        return value.startsWith("@json:", ignoreCase = true) ||
            value.startsWith("$") ||
            value.contains("{{$.")
    }

    fun select(root: JsonElement, rule: String): List<JsonElement> {
        val path = normalizePath(rule)
        val selected = query(root, path)
        val rows = mutableListOf<JsonElement>()
        selected.forEach { value ->
            val items = if (value is JsonArray) value.toList() else listOf(value)
            if (items.size > MAX_RESULTS - rows.size) throw LegadoSourceException("JSON_LIMIT", "JSONPath 列表超过限制")
            rows.addAll(items)
        }
        return rows
    }

    fun values(root: JsonElement, rule: String): List<String> {
        val value = rule.trim()
        if (value.isBlank()) return emptyList()
        rejectExecutableRule(value)
        val normalized = value.removePrefixIgnoreCase("@json:").trim()
        if (normalized.startsWith("$")) {
            val index = normalized.indexOf("##")
            val path = if (index < 0) normalized else normalized.substring(0, index).trim()
            val regex = if (index < 0) null else parseRegex(normalized.substring(index + 2))
            return query(root, path)
                .map(::scalar)
                .map { text -> regex?.let { it.first.replace(text, it.second) } ?: text }
                .filter(String::isNotBlank)
        }
        if (value.contains("{{")) return listOf(interpolate(root, value)).filter(String::isNotBlank)
        if (value.startsWith("/") || value.startsWith("https://") || value.startsWith("http://")) {
            return listOf(value)
        }
        throw LegadoSourceException("UNSUPPORTED_RULE", "JSON 响应只支持 JSONPath、静态 URL 或 JSONPath 模板")
    }

    fun value(root: JsonElement, rule: String): String =
        values(root, rule).joinToString("\n")

    fun interpolate(root: JsonElement, value: String): String =
        template.replace(value) { match ->
            val expression = match.groupValues[1].trim()
            val values = query(root, normalizePath(expression)).map(::scalar).filter(String::isNotBlank)
            if (values.size != 1) {
                throw LegadoSourceException("JSON_TEMPLATE", "JSONPath 模板必须提取一个非空值")
            }
            values.single()
        }

    private fun normalizePath(rule: String): String {
        rejectExecutableRule(rule)
        val path = rule.trim().removePrefixIgnoreCase("@json:").trim()
        if (path.length > 1024 || !(path == "$" || path.startsWith("$.") || path.startsWith("$["))) {
            throw LegadoSourceException("UNSUPPORTED_RULE", "JSONPath 必须是受支持的短属性路径")
        }
        return path
    }

    private fun query(root: JsonElement, path: String): List<JsonElement> {
        val steps = parseSteps(normalizePath(path))
        var current = listOf(root)
        steps.forEach { step ->
            val next = mutableListOf<JsonElement>()
            current.forEach { node ->
                val selected = apply(node, step)
                if (selected.size > MAX_RESULTS - next.size) {
                    throw LegadoSourceException("JSON_LIMIT", "JSONPath 提取结果超过限制")
                }
                next.addAll(selected)
            }
            current = next
        }
        return current
    }

    private fun parseSteps(path: String): List<Step> {
        val output = mutableListOf<Step>()
        var index = 1
        while (index < path.length) {
            when (path[index]) {
                '.' -> {
                    val recursive = index + 1 < path.length && path[index + 1] == '.'
                    index += if (recursive) 2 else 1
                    val start = index
                    while (index < path.length && path[index] != '.' && path[index] != '[') index++
                    val name = path.substring(start, index).trim()
                    if (!validName(name)) throw LegadoSourceException("UNSUPPORTED_RULE", "不支持的 JSONPath 属性表达式")
                    output += if (recursive) Step.Recursive(name) else Step.Property(name)
                }
                '[' -> {
                    val end = findBracketEnd(path, index)
                    val token = path.substring(index + 1, end).trim()
                    output += parseBracket(token)
                    index = end + 1
                }
                else -> throw IllegalArgumentException("不支持的 JSONPath 语法位置：" + index)
            }
        }
        if (output.size > 32) throw LegadoSourceException("JSON_LIMIT", "JSONPath 路径层数超过限制")
        return output
    }

    private fun findBracketEnd(path: String, start: Int): Int =
        path.indexOf(']', start + 1).takeIf { it >= 0 }
            ?: throw IllegalArgumentException("JSONPath 数组/属性括号未闭合")

    private fun validName(name: String): Boolean =
        name.isNotBlank() && name.all { it.isLetterOrDigit() || it == '_' || it == '-' }

    private fun rejectExecutableRule(rule: String) {
        if (listOf("@js:", "<js>", "@xpath:", "@css:", "webJs", "webView").any { rule.contains(it, true) }) {
            throw LegadoSourceException("UNSUPPORTED_RULE", "JSON 响应不执行 JavaScript、XPath 或其他脚本规则")
        }
    }

    private fun parseBracket(token: String): Step {
        if (token == "*") return Step.Wildcard
        token.toIntOrNull()?.let { return Step.Index(it) }
        val names = token.split(',').map { it.trim() }
        if (names.isEmpty() || names.any { item ->
                item.length < 3 || item.first().code !in setOf(34, 39) ||
                    item.last() != item.first() || !validName(item.substring(1, item.length - 1))
            }) {
            throw LegadoSourceException("UNSUPPORTED_RULE", "JSONPath 不支持 filter、script、slice 或未识别的括号语法")
        }
        val properties = names.map { it.substring(1, it.length - 1) }
        return if (properties.size == 1) Step.Property(properties.single()) else Step.Union(properties)
    }

    private fun apply(node: JsonElement, step: Step): List<JsonElement> = when (step) {
        is Step.Property -> property(node, step.name)
        is Step.Union -> step.names.flatMap { property(node, it) }
        is Step.Index -> (node as? JsonArray)?.let { array ->
            val normalized = if (step.value < 0) array.size + step.value else step.value
            array.getOrNull(normalized)?.let(::listOf).orEmpty()
        }.orEmpty()
        is Step.Wildcard -> when (node) {
            is JsonArray -> node.toList()
            is JsonObject -> node.values.toList()
            else -> emptyList()
        }
        is Step.Recursive -> recursive(node, step.name)
    }

    private fun property(node: JsonElement, name: String, depth: Int = 0): List<JsonElement> {
        if (depth > 64) throw LegadoSourceException("JSON_LIMIT", "JSON 数据嵌套层数超过限制")
        return when (node) {
            is JsonObject -> node[name]?.let(::listOf).orEmpty()
            is JsonArray -> {
                val found = mutableListOf<JsonElement>()
                node.forEach { child ->
                    val values = property(child, name, depth + 1)
                    if (values.size > MAX_RESULTS - found.size) {
                        throw LegadoSourceException("JSON_LIMIT", "JSONPath 提取结果超过限制")
                    }
                    found.addAll(values)
                }
                found
            }
            else -> emptyList()
        }
    }

    private fun recursive(node: JsonElement, name: String): List<JsonElement> {
        val result = mutableListOf<JsonElement>()
        var visited = 0
        fun visit(value: JsonElement, depth: Int) {
            if (++visited > 100_000 || depth > 64) {
                throw LegadoSourceException("JSON_LIMIT", "JSONPath 递归查询超过限制")
            }
            when (value) {
                is JsonObject -> value.forEach { (key, child) ->
                    if (key == name) {
                        if (result.size >= MAX_RESULTS) throw LegadoSourceException("JSON_LIMIT", "JSONPath 提取结果超过限制")
                        result += child
                    }
                    visit(child, depth + 1)
                }
                is JsonArray -> value.forEach { visit(it, depth + 1) }
                else -> Unit
            }
        }
        visit(node, 0)
        return result
    }

    private fun scalar(value: JsonElement): String = when (value) {
        JsonNull -> ""
        is JsonPrimitive -> value.contentOrNull ?: value.toString()
        else -> value.toString()
    }

    private fun parseRegex(value: String): Pair<Regex, String> {
        val parts = value.split("##", limit = 2)
        val regex = runCatching { Regex(parts.firstOrNull().orEmpty()) }.getOrElse {
            throw LegadoSourceException("REGEX", "JSONPath 正则规则无法编译：" + it.message.orEmpty())
        }
        return regex to parts.getOrNull(1).orEmpty()
    }

    private fun String.removePrefixIgnoreCase(prefix: String): String =
        if (startsWith(prefix, ignoreCase = true)) substring(prefix.length) else this
}
