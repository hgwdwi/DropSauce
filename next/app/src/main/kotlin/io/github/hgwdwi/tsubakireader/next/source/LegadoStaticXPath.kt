package io.github.hgwdwi.tsubakireader.next.source

import org.jsoup.nodes.Element

/**
 * A deliberately narrow, context-scoped HTML XPath subset.
 * No XPath engine, variables, functions other than terminal text(), or script execution.
 * Positional predicates are one-based and evaluated per parent, as in XPath.
 */
internal object LegadoStaticXPath {
    private const val MAX_RULE_LENGTH = 512
    private const val MAX_STEPS = 12
    private const val MAX_VISITS = 100_000
    private const val MAX_RESULTS = 10_000
    private val elementStep = Regex("""^([A-Za-z][A-Za-z0-9_-]*|\*)(?:\[(?:([1-9][0-9]{0,4})|@([A-Za-z][A-Za-z0-9_-]*)(?:=(?:'([^'/\[\]]*)'|"([^"/\[\]]*)"))?)\])?$""")
    private val attributeStep = Regex("""^@([A-Za-z][A-Za-z0-9_-]*)$""")

    private data class Step(val descendant: Boolean, val tag: String,
        val position: Int?, val attribute: String?, val attributeValue: String?)
    private data class Path(val steps: List<Step>, val terminal: String?)

    fun isXPath(rule: String): Boolean {
        val value = rule.trim()
        return value.startsWith("@xpath:", true) || value.startsWith("//") || value.startsWith(".//")
    }

    fun supports(rule: String): Boolean = runCatching {
        parse(rule.substringBefore("##"))
    }.isSuccess

    private fun fail(): Nothing = throw LegadoSourceException(
        "UNSUPPORTED_RULE", "XPath 超出静态子集，仅支持子元素、后代、位置、属性与 text()"
    )

    private fun parse(rule: String): Path {
        var path = rule.trim()
        if (path.startsWith("@xpath:", true)) path = path.substring(7).trim()
        if (path.isEmpty() || path.length > MAX_RULE_LENGTH) fail()
        if (path.startsWith(".")) path = path.substring(1)
        if (!path.startsWith("/")) fail()
        val steps = mutableListOf<Step>()
        var terminal: String? = null
        while (path.isNotEmpty()) {
            val descendant = path.startsWith("//")
            if (!path.startsWith("/")) fail()
            path = path.substring(if (descendant) 2 else 1)
            val part = path.substringBefore('/')
            path = path.substring(part.length)
            if (part.isEmpty()) fail()
            if (part == "text()" || attributeStep.matches(part)) {
                if (descendant || path.isNotEmpty() || steps.isEmpty()) fail()
                terminal = part
                break
            }
            val match = elementStep.matchEntire(part) ?: fail()
            val g = match.groups
            steps += Step(descendant, g[1]!!.value, g[2]?.value?.toInt(),
                g[3]?.value, g[4]?.value ?: g[5]?.value)
            if (steps.size > MAX_STEPS) fail()
        }
        if (steps.isEmpty()) fail()
        return Path(steps, terminal)
    }

    private fun select(context: Element, path: Path): List<Element> {
        var current = listOf(context)
        var visits = 0
        fun visit() {
            if (++visits > MAX_VISITS) throw LegadoSourceException("XPATH", "XPath 节点访问超过限制")
        }
        for (step in path.steps) {
            val result = LinkedHashSet<Element>()
            fun matchChildren(parent: Element) {
                var matched = 0
                for (child in parent.children()) {
                    visit()
                    if (step.tag != "*" && !child.tagName().equals(step.tag, true)) continue
                    if (step.attribute != null && (!child.hasAttr(step.attribute) ||
                            (step.attributeValue != null && child.attr(step.attribute) != step.attributeValue))) continue
                    matched++
                    if (step.position == null || matched == step.position) {
                        result.add(child)
                        if (result.size > MAX_RESULTS) throw LegadoSourceException("XPATH", "XPath 结果超过限制")
                    }
                    if (step.position != null && matched >= step.position) break
                }
            }
            for (parent in current) {
                if (step.descendant) {
                    for (descendant in parent.getAllElements()) {
                        visit()
                        matchChildren(descendant)
                    }
                } else matchChildren(parent)
            }
            current = result.toList()
        }
        return current
    }

    fun elements(context: Element, rule: String): List<Element> {
        val path = parse(rule)
        if (path.terminal != null) fail()
        return select(context, path)
    }

    fun values(context: Element, rule: String): List<String> {
        val path = parse(rule)
        return select(context, path).flatMap { element ->
            when {
                path.terminal == "text()" -> element.textNodes().map { it.text().trim() }
                path.terminal != null -> listOf(element.attr(path.terminal.substring(1)))
                else -> listOf(element.text())
            }
        }.filter(String::isNotBlank)
    }
}
