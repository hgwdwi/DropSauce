package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.*
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Entities

/**
 * Deterministic subset of Legado selectors. No JS, native bridge, or network.
 * Supports explicit CSS, common default selectors, XPath node selections,
 * basic JSONPath, and fallback/concatenation. Unsupported syntax fails closed.
 */
internal class LegadoStaticRule private constructor(
    private val branches: List<Branch>,
    private val operator: String?,
    private val list: Boolean,
    private val replacement: LegadoReplacement?,
    private val writes: Map<String, LegadoStaticRule> = emptyMap(),
    private val dynamic: LegadoDynamicRule? = null,
) {
    private enum class Mode { CSS, DEFAULT, XPATH, JSON, VARIABLE }
    private data class Branch(val mode: Mode, val expression: String, val extraction: String?)
    private data class Step(val selector: String, val index: Int?)
    val extractions: Set<String> get() = branches.mapNotNull { it.extraction }.toSet()

    /** Metadata is normalized according to each actual result, not the first fallback branch. */
    fun metadataValues(root: Any, variables: LegadoVariables): List<String> =
        evaluate(root, false, variables).mapNotNull { value ->
            val text = value.asText() ?: return@mapNotNull null
            val replaced = replacement?.apply(text) ?: text
            if (value is Html) Jsoup.parseBodyFragment(replaced).text() else replaced
        }

    fun elements(root: Any, variables: LegadoVariables = LegadoVariables()): List<Any> = evaluate(root, false, variables)

    fun values(root: Any, variables: LegadoVariables = LegadoVariables()): List<String> = evaluate(root, false, variables).mapNotNull { it.asText() }.map { replacement?.apply(it) ?: it }

    fun body(root: Any, variables: LegadoVariables = LegadoVariables()): String = evaluate(root, true, variables).mapNotNull { value ->
        when (value) {
            is Html -> replacement?.apply(value.value) ?: value.value
            else -> value.asText()?.let { "<p>" + Entities.escape(replacement?.apply(it) ?: it).replace("\n", "<br>") + "</p>" }
        }
    }.joinToString("\n")

    private data class Html(val value: String)

    private fun Any.asText(): String? = when (this) {
        is Html -> value
        is Element -> text()
        is JsonPrimitive -> contentOrNull
        is JsonNull -> null
        is JsonElement -> toString()
        is String -> this
        else -> null
    }

    private fun evaluate(root: Any, body: Boolean, variables: LegadoVariables): List<Any> {
        dynamic?.let { return it.evaluate(root, variables) }
        for ((key, rule) in writes) variables.put(key, rule.values(root, variables).firstOrNull().orEmpty())
        val out = ArrayList<Any>()
        val groups = ArrayList<List<Any>>()
        for (branch in branches) {
            val result = when (branch.mode) {
                Mode.JSON -> LegadoJsonPath.parse(branch.expression).select(root)
                Mode.VARIABLE -> listOfNotNull(variables.get(branch.expression))
                Mode.CSS, Mode.DEFAULT, Mode.XPATH -> {
                    val element = root as? Element ?: continue
                    val selected = when (branch.mode) {
                        Mode.CSS -> if (branch.expression.isEmpty()) listOf(element) else element.select(branch.expression)
                        Mode.XPATH -> if (branch.expression == ".") listOf(element) else element.selectXpath(branch.expression)
                        else -> defaultSelect(element, branch.expression)
                    }
                    if (list) selected else selected.map { node ->
                        when (branch.extraction) {
                            "html" -> Html(node.html())
                            "all" -> Html(node.outerHtml())
                            "ownText" -> node.ownText()
                            "textNodes" -> node.textNodes().joinToString("\n") { it.wholeText }
                            "text" -> if (body) LegadoTextExtractor.extract(node) else node.text()
                            null -> if (body) LegadoTextExtractor.extract(node) else node.text()
                            else -> node.attr(branch.extraction)
                        }
                    }
                }
            }.take(MAX_RESULTS)
            val usable = if (list) result else result.filter { !it.asText().isNullOrBlank() }
            if (operator == "||" && usable.isNotEmpty()) return usable
            if (operator == "%%") { groups.add(usable); continue }
            out.addAll(usable.take(MAX_RESULTS - out.size))
            if (out.size >= MAX_RESULTS) break
        }
        if (operator == "%%" && groups.isNotEmpty()) {
            for (i in groups[0].indices) {
                for (group in groups) {
                    group.getOrNull(i)?.let { out.add(it) }
                    if (out.size >= MAX_RESULTS) return out
                }
            }
        }
        return out
    }

    companion object {
        private const val MAX_RESULTS = 10000
        private val blocked = listOf("@regex:")
        private val extractors = setOf("text", "ownText", "textNodes", "html", "all", "href", "src", "content", "title", "data-src", "data-original")
        private val childrenStep = Regex("""children(?:\.(-?\d+))?""")
        private val defaultStep = Regex("""(class|id|tag|text)\.([^@.]+)(?:\.(-?\d+))?""")
        private val xpathDirect = Regex("""(?:@[A-Za-z_][A-Za-z0-9_:-]*|text\(\))""")
        private val xpathAttribute = Regex("""/(@[A-Za-z_][A-Za-z0-9_:-]*|text\(\))$""")

        fun parse(raw: String, list: Boolean): LegadoStaticRule {
            require(raw.length in 1..2048 && blocked.none { raw.contains(it, true) }) { "Unsupported dynamic rule" }
            if (LegadoDynamicRule.recognizes(raw)) {
                require(!list) { "Dynamic list rules are unsupported" }
                return LegadoStaticRule(emptyList(), null, false, null, dynamic = LegadoDynamicRule.parse(raw))
            }
            val (ruleText, writes) = parseWrites(raw)
            val delimiter = ruleText.indexOf("##")
            require(!list || delimiter < 0) { "Replacement is not a list rule" }
            val replacement = if (delimiter >= 0) LegadoReplacement.parse(ruleText.substring(delimiter)) else null
            val selector = if (delimiter >= 0) ruleText.substring(0, delimiter).ifBlank { "all" } else ruleText
            val (parts, op) = split(selector)
            require(parts.size <= 16)
            val branches = parts.filter { it.isNotBlank() }.map { part ->
                val rule = part.trim()
                require(rule.isNotEmpty())
                when {
                    rule.startsWith("@get:", true) -> {
                        require(!list)
                        val key = rule.substring(5).removePrefix("{").removeSuffix("}")
                        require(LegadoVariables.validKey(key))
                        Branch(Mode.VARIABLE, key, null)
                    }
                    rule.startsWith("@json:", true) || rule.startsWith("$.") || rule.startsWith("$[") || rule == "$" -> {
                        val expression = if (rule.startsWith("@json:", true)) rule.substring(6).trim() else rule
                        LegadoJsonPath.parse(expression)
                        Branch(Mode.JSON, expression, null)
                    }
                    rule.startsWith("@xpath:", true) || rule.startsWith("//") || rule.startsWith("./") -> {
                        var expression = if (rule.startsWith("@xpath:", true)) rule.substring(7).trim() else rule
                        val direct = xpathDirect.matchEntire(expression)
                        val suffix = xpathAttribute.find(expression)
                        require(!list || (direct == null && suffix == null)) { "XPath list requires elements" }
                        val extraction = when {
                            direct != null -> {
                                expression = "."
                                direct.value.let { if (it == "text()") "textNodes" else it.substring(1) }
                            }
                            suffix != null -> {
                                expression = expression.substring(0, suffix.range.first).ifBlank { "." }
                                suffix.groupValues[1].let { if (it == "text()") "text" else it.substring(1) }
                            }
                            else -> null
                        }
                        require(expression.isNotBlank() && expression.length <= 512)
                        if (expression != ".") Jsoup.parse("").selectXpath(expression)
                        Branch(Mode.XPATH, expression, extraction)
                    }
                    rule.startsWith("@css:", true) -> {
                        val expr = rule.substring(5).trim()
                        val at = cssExtractionSeparator(expr)
                        val selector = if (list) expr else if (at >= 0) expr.substring(0, at).trim() else expr
                        val extraction = if (list) null else if (at >= 0) expr.substring(at + 1).trim() else "text"
                        require(list || extraction in extractors)
                        if (selector.isNotEmpty()) Jsoup.parse("").select(selector)
                        Branch(Mode.CSS, selector, extraction)
                    }
                    else -> {
                        val expr = rule.removePrefix("@@")
                        val steps = expr.split('@')
                        val extraction = if (list) null else steps.last().takeIf { it in extractors }
                            ?: error("Default rule requires a supported extraction")
                        val path = (if (list) steps else steps.dropLast(1)).joinToString("@")
                        parseDefault(path)
                        Branch(Mode.DEFAULT, path, extraction)
                    }
                }
            }
            require(branches.isNotEmpty() || writes.isNotEmpty())
            return LegadoStaticRule(branches, op, list, replacement, writes)
        }

        /** Strict JSON object form of @put, with static selectors only. */
        private fun parseWrites(raw: String): Pair<String, Map<String, LegadoStaticRule>> {
            val start = raw.indexOf("@put:", ignoreCase = true)
            if (start < 0) return raw to emptyMap()
            require(start == 0 || raw.substring(0, start).isNotBlank())
            val begin = start + 5
            require(raw.getOrNull(begin) == '{')
            var depth = 0
            var quoted = false
            var escaped = false
            var end = -1
            for (i in begin until raw.length) {
                val ch = raw[i]
                if (escaped) escaped = false
                else if (quoted && ch == '\\') escaped = true
                else if (ch == '"') quoted = !quoted
                else if (!quoted && ch == '{') depth++
                else if (!quoted && ch == '}') {
                    depth--
                    if (depth == 0) { end = i + 1; break }
                }
            }
            require(end > begin)
            val map = Json.parseToJsonElement(raw.substring(begin, end)) as? JsonObject
                ?: error("Invalid @put object")
            require(map.size in 1..16)
            val writes = map.entries.associate { (key, value) ->
                require(LegadoVariables.validKey(key) && value is JsonPrimitive && value.isString)
                val selector = value.content
                require(!selector.contains("@put:", true) && !selector.contains("@get:", true))
                key to parse(selector, false)
            }
            val remaining = (raw.substring(0, start) + raw.substring(end)).trim()
            require(!remaining.contains("@put:", true))
            return remaining to writes
        }

        /** Split only top-level operators, not CSS attributes or quoted XPath predicates. */
        private fun split(raw: String): Pair<List<String>, String?> {
            val parts = ArrayList<String>()
            var quote: Char? = null
            var depth = 0
            var escaped = false
            var start = 0
            var operator: String? = null
            var i = 0
            while (i < raw.length) {
                val ch = raw[i]
                if (escaped) escaped = false
                else if (ch == '\\') escaped = true
                else if (quote != null) { if (ch == quote) quote = null }
                else if (ch == '\'' || ch == '"') quote = ch
                else if (ch == '[' || ch == '(') depth++
                else if (ch == ']' || ch == ')') depth--
                else if (depth == 0 && i + 1 < raw.length && raw.substring(i, i + 2) in setOf("&&", "||", "%%")) {
                    val op = raw.substring(i, i + 2)
                    require(operator == null || operator == op) { "Mixed rule operators unsupported" }
                    operator = op
                    parts.add(raw.substring(start, i))
                    i++
                    start = i + 1
                }
                require(depth >= 0)
                i++
            }
            require(quote == null && depth == 0)
            parts.add(raw.substring(start))
            return parts to operator
        }

        /** Ignore @ inside CSS attributes, quoted strings and pseudo-class arguments. */
        private fun cssExtractionSeparator(expr: String): Int {
            var quote: Char? = null
            var depth = 0
            var escaped = false
            var separator = -1
            for ((i, ch) in expr.withIndex()) {
                when {
                    escaped -> escaped = false
                    ch == '\\' -> escaped = true
                    quote != null -> if (ch == quote) quote = null
                    ch == '\'' || ch == '"' -> quote = ch
                    ch == '[' || ch == '(' -> depth++
                    ch == ']' || ch == ')' -> depth--
                    ch == '@' && depth == 0 -> separator = i
                }
                require(depth >= 0)
            }
            require(quote == null && depth == 0 && !escaped)
            return separator
        }

        private fun parseIndex(raw: String): Int? =
            if (raw.isEmpty()) null else raw.toInt().also { require(it in -MAX_RESULTS..MAX_RESULTS) }

        private fun parseDefault(expr: String): List<Step> {
            if (expr.isBlank()) return emptyList()
            val steps = expr.split('@')
            require(steps.size <= 32) { "Default selector step limit exceeded" }
            return steps.map { step ->
                val children = childrenStep.matchEntire(step)
                if (children != null) return@map Step(":scope > *", parseIndex(children.groupValues[1]))
                val match = defaultStep.matchEntire(step) ?: error("Unsupported default selector: $step")
                val kind = match.groupValues[1]
                val value = match.groupValues[2]
                require(value.matches(Regex("""[\p{L}\p{N}_-]+"""))) { "Unsupported default selector value" }
                val selector = when (kind) {
                    "class" -> ".$value"
                    "id" -> "#$value"
                    "tag" -> value
                    else -> ":containsOwn($value)"
                }
                Step(selector, parseIndex(match.groupValues[3]))
            }
        }

        private fun defaultSelect(root: Element, expression: String): List<Element> {
            var current = listOf(root)
            for (step in parseDefault(expression)) {
                val next = ArrayList<Element>()
                for (node in current) {
                    val matches = if (step.selector == ":scope > *") node.children().toList()
                        else node.select(step.selector).filterNot { it === node }
                    val selected = if (step.index == null) matches else {
                        val i = if (step.index < 0) matches.size + step.index else step.index
                        listOfNotNull(matches.getOrNull(i))
                    }
                    next.addAll(selected.take(MAX_RESULTS - next.size))
                    if (next.size >= MAX_RESULTS) break
                }
                current = next
            }
            return current
        }

    }
}
