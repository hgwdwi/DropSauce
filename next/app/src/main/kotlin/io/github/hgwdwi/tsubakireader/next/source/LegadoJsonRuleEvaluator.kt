package io.github.hgwdwi.tsubakireader.next.source

import kotlinx.serialization.json.Json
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
internal object LegadoJsonRuleEvaluator {
    private sealed interface Step {
        data class Property(val name: String) : Step
        data class Union(val names: List<String>) : Step
        data class Index(val value: Int) : Step
        data class Recursive(val name: String) : Step
        data object Wildcard : Step
    }

    private val template = Regex("\\{\\{(.*?)}}", RegexOption.DOT_MATCHES_ALL)

    fun isJsonRule(rule: String): Boolean {
        val value = rule.trim()
        return value.startsWith("@json:", ignoreCase = true) ||
            value.startsWith("$") ||
            value.contains("{{$.")
    }

    fun select(root: JsonElement, rule: String): List<JsonElement> {
        val path = normalizePath(rule)
        val selected = query(root, path)
        return selected.flatMap { value ->
            if (value is JsonArray) value.toList() else listOf(value)
        }
    }

    fun values(root: JsonElement, rule: String): List<String> {
        val value = rule.trim()
        if (value.isBlank()) return emptyList()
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
        return listOf(value)
    }

    fun value(root: JsonElement, rule: String): String =
        values(root, rule).joinToString("\\n")

    fun interpolate(root: JsonElement, value: String): String =
        template.replace(value) { match ->
            val expression = match.groupValues[1].trim()
            runCatching {
                query(root, normalizePath(expression)).firstOrNull()?.let(::scalar).orEmpty()
            }.getOrDefault("")
        }

    private fun normalizePath(rule: String): String {
        val path = rule.trim().removePrefixIgnoreCase("@json:").trim()
        require(path == "$" || path.startsWith("$.") || path.startsWith("$[") || path.startsWith("$..")) {
            "JSONPath 必须以 $ 开头"
        }
        return path
    }

    private fun query(root: JsonElement, path: String): List<JsonElement> {
        val steps = parseSteps(path)
        var current = listOf(root)
        steps.forEach { step ->
            current = current.flatMap { node -> apply(node, step) }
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
                    require(name.isNotBlank()) { "JSONPath 属性名为空" }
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
        return output
    }

    private fun findBracketEnd(path: String, start: Int): Int {
        var quote: Char? = null
        for (index in start + 1 until path.length) {
            val char = path[index]
            if (quote != null) {
                if (char == quote && (index == 0 || path[index - 1] != '\\\\')) quote = null
            } else {
                when (char) {
                    '\\'', '"' -> quote = char
                    ']' -> return index
                }
            }
        }
        throw IllegalArgumentException("JSONPath 数组/属性括号未闭合")
    }

    private fun parseBracket(token: String): Step {
        require(token.isNotBlank()) { "JSONPath 空括号不受支持" }
        if (token == "*") return Step.Wildcard
        token.toIntOrNull()?.let { return Step.Index(it) }
        val names = Regex("""['"]([^'"]+)['"]""")
            .findAll(token)
            .map { it.groupValues[1] }
            .toList()
        if (names.isNotEmpty()) return if (names.size == 1) Step.Property(names.single()) else Step.Union(names)
        return Step.Property(token.trim().trim('\\'', '"'))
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

    private fun property(node: JsonElement, name: String): List<JsonElement> = when (node) {
        is JsonObject -> node[name]?.let(::listOf).orEmpty()
        is JsonArray -> node.flatMap { child -> property(child, name) }
        else -> emptyList()
    }

    private fun recursive(node: JsonElement, name: String): List<JsonElement> {
        val result = mutableListOf<JsonElement>()
        fun visit(value: JsonElement) {
            when (value) {
                is JsonObject -> value.forEach { (key, child) ->
                    if (key == name) result += child
                    visit(child)
                }
                is JsonArray -> value.forEach(::visit)
                else -> Unit
            }
        }
        visit(node)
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
