package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.*

/**
 * Bounded JSONPath subset. Filters compare a fixed relative property path with
 * a scalar literal; no code evaluation, computed keys, regex or boolean expressions.
 */
internal class LegadoJsonPath private constructor(private val steps: List<Step>) {
    private sealed interface Step {
        data class Properties(val names: List<String>) : Step
        data class Recursive(val name: String) : Step
        data class Indices(val indices: List<Int>) : Step
        data class Slice(val start: Int?, val end: Int?, val step: Int) : Step
        data class Filter(val names: List<String>, val operator: String, val literal: JsonPrimitive) : Step
        data object Wildcard : Step
    }

    fun select(root: Any): List<JsonElement> {
        var current = listOfNotNull(root as? JsonElement)
        var work = 0
        fun spend() {
            require(++work <= MAX_WORK) { "JSONPath aggregate work limit exceeded" }
        }
        for (step in steps) {
            val out = ArrayList<JsonElement>()
            fun add(value: JsonElement?) {
                spend()
                if (value != null && value !is JsonNull) {
                    require(out.size < LIMIT) { "JSONPath result limit exceeded" }
                    out.add(value)
                }
            }
            for (node in current) {
                spend()
                when (step) {
                    is Step.Properties -> if (node is JsonObject) {
                        for (name in step.names) add(node[name])
                    }
                    is Step.Indices -> if (node is JsonArray) {
                        for (index in step.indices) add(node.getOrNull(if (index < 0) node.size + index else index))
                    }
                    is Step.Slice -> if (node is JsonArray) {
                        val size = node.size.toLong()
                        val forward = step.step > 0
                        fun bound(index: Int?, default: Long): Long =
                            if (index == null) default else
                                (if (index < 0) size + index else index.toLong())
                                    .coerceIn(if (forward) 0L else -1L, if (forward) size else size - 1)
                        var i = bound(step.start, if (forward) 0L else size - 1)
                        val end = bound(step.end, if (forward) size else -1L)
                        while (if (forward) i < end else i > end) {
                            add(node[i.toInt()])
                            i += step.step.toLong()
                        }
                    }
                    Step.Wildcard -> when (node) {
                        is JsonArray -> node.forEach(::add)
                        is JsonObject -> node.values.forEach(::add)
                        else -> Unit
                    }
                    is Step.Filter -> if (node is JsonArray) {
                        for (candidate in node) {
                            spend()
                            var value: JsonElement? = candidate
                            for (name in step.names) {
                                spend()
                                value = (value as? JsonObject)?.get(name)
                                if (value == null) break
                            }
                            if (matches(value, step)) add(candidate)
                        }
                    }
                    is Step.Recursive -> {
                        // Iterators avoid constructing a second copy of wide subtrees.
                        val stack = ArrayDeque<Iterator<JsonElement>>()
                        stack.addLast(listOf(node).iterator())
                        while (stack.isNotEmpty()) {
                            val cursor = stack.last()
                            if (!cursor.hasNext()) {
                                stack.removeLast()
                                continue
                            }
                            spend()
                            val value = cursor.next()
                            val children = when (value) {
                                is JsonObject -> {
                                    add(value[step.name])
                                    value.values.iterator()
                                }
                                is JsonArray -> value.iterator()
                                else -> null
                            }
                            if (children != null && children.hasNext()) {
                                require(stack.size < MAX_DEPTH) { "JSONPath depth limit exceeded" }
                                stack.addLast(children)
                            }
                        }
                    }
                }
            }
            current = out
        }
        return current.filterNot { it is JsonNull }
    }

    private fun matches(value: JsonElement?, filter: Step.Filter): Boolean {
        val actual = value as? JsonPrimitive ?: return false
        val expected = filter.literal
        // Numeric values compare exactly, without converting strings or booleans.
        fun number(p: JsonPrimitive) =
            if (p.isString || p is JsonNull || p.content.length > 128) null
            else p.content.toBigDecimalOrNull()
        val a = number(actual)
        val b = number(expected)
        val equal = if (a != null && b != null) a.compareTo(b) == 0 else actual == expected
        return when (filter.operator) {
            "==" -> equal
            "!=" -> !equal
            else -> {
                if (a == null || b == null) return false
                val order = a.compareTo(b)
                when (filter.operator) {
                    "<" -> order < 0
                    "<=" -> order <= 0
                    ">" -> order > 0
                    ">=" -> order >= 0
                    else -> false
                }
            }
        }
    }

    companion object {
        private const val LIMIT = 10000
        private const val MAX_WORK = 100000
        private const val MAX_DEPTH = 256
        private val namePattern = Regex("""[A-Za-z_][A-Za-z0-9_-]*""")
        private val integer = Regex("""-?\d+""")
        private val predicate = Regex("""\?\(\s*@((?:\.[A-Za-z_][A-Za-z0-9_-]*){1,8})\s*(==|!=|<=|>=|<|>)\s*(.+?)\s*\)""")
        private val numericLiteral = Regex("""-?(?:0|[1-9]\d*)(?:\.\d+)?(?:[eE][+-]?\d+)?""")

        fun parse(path: String): LegadoJsonPath {
            require(path.startsWith("$") && path.length <= 512)
            var offset = 1
            val steps = ArrayList<Step>()
            while (offset < path.length) {
                require(steps.size < 32) { "JSONPath segment limit exceeded" }
                when {
                    path.startsWith("..", offset) || path[offset] == '.' -> {
                        val recursive = path.startsWith("..", offset)
                        offset += if (recursive) 2 else 1
                        if (!recursive && path.getOrNull(offset) == '*') {
                            steps.add(Step.Wildcard)
                            offset++
                        } else {
                            val match = namePattern.find(path, offset)
                            require(match != null && match.range.first == offset) { "Unsupported JSONPath name" }
                            steps.add(if (recursive) Step.Recursive(match.value) else Step.Properties(listOf(match.value)))
                            offset = match.range.last + 1
                        }
                    }
                    path[offset] == '[' -> {
                        val end = bracketEnd(path, offset)
                        steps.add(parseBracket(path.substring(offset + 1, end).trim()))
                        offset = end + 1
                    }
                    else -> error("Unsupported JSONPath segment")
                }
            }
            return LegadoJsonPath(steps)
        }

        private fun bracketEnd(path: String, start: Int): Int {
            var quote: Char? = null
            var escaped = false
            for (i in start + 1 until path.length) {
                val ch = path[i]
                when {
                    escaped -> escaped = false
                    quote != null && ch == '\\' -> escaped = true
                    quote != null -> if (ch == quote) quote = null
                    ch == '\'' || ch == '"' -> quote = ch
                    ch == ']' -> return i
                    ch == '[' -> error("Nested JSONPath bracket unsupported")
                }
            }
            error("Unclosed JSONPath bracket")
        }

        private fun parseBracket(raw: String): Step {
            require(raw.isNotEmpty())
            if (raw == "*") return Step.Wildcard
            if (raw.startsWith("?")) {
                val match = predicate.matchEntire(raw) ?: error("Unsupported JSONPath predicate")
                val names = match.groupValues[1].removePrefix(".").split('.')
                val op = match.groupValues[2]
                val literal = parseLiteral(match.groupValues[3].trim())
                require(op in setOf("==", "!=") || (!literal.isString && numericLiteral.matches(literal.content))) {
                    "Ordered comparisons require numeric literals"
                }
                return Step.Filter(names, op, literal)
            }
            if (raw.first() == '\'' || raw.first() == '"') {
                val names = splitQuoted(raw).map { parseQuoted(it) }
                require(names.size in 1..100 && names.all { it.isNotEmpty() })
                return Step.Properties(names)
            }
            if (':' in raw) {
                val parts = raw.split(':').map { it.trim() }
                require(parts.size in 2..3 && parts.all { it.isEmpty() || integer.matches(it) })
                val stride = parts.getOrNull(2)?.takeIf { it.isNotEmpty() }?.toInt() ?: 1
                require(stride in -10000..10000 && stride != 0)
                return Step.Slice(parts[0].takeIf { it.isNotEmpty() }?.toInt(),
                    parts[1].takeIf { it.isNotEmpty() }?.toInt(), stride)
            }
            val indices = raw.split(',').map { it.trim() }
            require(indices.size in 1..100 && indices.all { integer.matches(it) })
            return Step.Indices(indices.map { it.toInt() })
        }

        private fun splitQuoted(raw: String): List<String> {
            val parts = ArrayList<String>()
            var quote: Char? = null
            var escaped = false
            var start = 0
            for ((i, ch) in raw.withIndex()) {
                when {
                    escaped -> escaped = false
                    quote != null && ch == '\\' -> escaped = true
                    quote != null -> if (ch == quote) quote = null
                    ch == '\'' || ch == '"' -> quote = ch
                    ch == ',' -> {
                        parts.add(raw.substring(start, i).trim())
                        start = i + 1
                    }
                }
            }
            require(quote == null && !escaped)
            parts.add(raw.substring(start).trim())
            return parts
        }

        private fun parseQuoted(raw: String): String {
            require(raw.length >= 2 && raw.first() in listOf('\'', '"') && raw.last() == raw.first())
            val quote = raw.first()
            val out = StringBuilder()
            var i = 1
            while (i < raw.lastIndex) {
                val ch = raw[i++]
                require(ch != quote && !ch.isISOControl())
                if (ch == '\\') {
                    require(i < raw.lastIndex)
                    val next = raw[i++]
                    require(next == quote || next == '\\') { "Unsupported quoted escape" }
                    out.append(next)
                } else out.append(ch)
            }
            return out.toString()
        }

        private fun parseLiteral(raw: String): JsonPrimitive {
            require(raw.length in 1..128)
            if (raw.first() == '\'' || raw.first() == '"') return JsonPrimitive(parseQuoted(raw))
            require(raw in setOf("true", "false", "null") || numericLiteral.matches(raw)) {
                "Unsupported JSONPath literal"
            }
            val value = Json.parseToJsonElement(raw) as? JsonPrimitive ?: error("Invalid JSONPath literal")
            if (numericLiteral.matches(raw)) require(value.content.toBigDecimalOrNull() != null)
            return value
        }
    }
}
