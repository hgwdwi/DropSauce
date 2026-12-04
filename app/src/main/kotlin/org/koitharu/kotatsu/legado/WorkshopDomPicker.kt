package org.koitharu.kotatsu.legado

import org.jsoup.Jsoup
import org.jsoup.nodes.Element

/** A local structural preview, not a WebView: never renders or fetches resources. */
internal object WorkshopDomPicker {
    enum class Target { ROW, BODY, IMAGE }
    data class Choice(val selector: String, val matches: Int)
    data class Node(val tag: String, val depth: Int, val text: String,
        val choices: List<Choice>, val imageAttributes: List<String>)
    data class Result(val nodes: List<Node>, val truncated: Boolean)

    private const val MAX_NODES = 4000
    private const val MAX_VISIBLE = 60
    private const val MAX_CHOICES = 6
    private val identifier = Regex("[A-Za-z_][A-Za-z0-9_-]{0,63}")
    private val excluded = "script,style,noscript,iframe,object,embed,form,nav,header,footer,aside,template,[hidden]"
    private val containers = setOf("div", "li", "article", "section", "tr", "dd", "dt", "p", "main", "ul", "ol")
    private val imageAttributes = listOf("src", "data-src", "data-original")

    private fun atoms(node: Element): List<String> {
        val tag = node.normalName()
        if (!identifier.matches(tag)) return emptyList()
        return buildList {
            node.id().takeIf(identifier::matches)?.let { add("#$it") }
            node.classNames().filter(identifier::matches).sorted().take(2).forEach { add("$tag.$it") }
            add(tag)
        }
    }

    fun inspect(raw: String, target: Target): Result {
        require(raw.length in 1..SourceWorkshop.MAX_SAMPLE_CHARS &&
            raw.toByteArray(Charsets.UTF_8).size <= SourceWorkshop.MAX_SAMPLE_CHARS)
        val doc = Jsoup.parse(raw)
        require(doc.getAllElements().size <= MAX_NODES)
        doc.select(excluded).remove()
        val eligible = doc.body().getAllElements().filter { node ->
            when (target) {
                Target.ROW -> node.normalName() in containers && node.selectFirst("a[href]") != null
                Target.BODY -> node.normalName() in containers && node.text().isNotBlank()
                Target.IMAGE -> node.normalName() == "img" &&
                    imageAttributes.any { node.attr(it).isNotBlank() }
            }
        }
        val counts = HashMap<String, List<Element>>()
        val nodes = eligible.take(MAX_VISIBLE).mapNotNull { node ->
            val own = atoms(node)
            val parent = node.parent()?.let(::atoms)?.firstOrNull { it.startsWith("#") || '.' in it }
            val selectors = buildList {
                if (parent != null) own.filterNot { it.startsWith("#") }.forEach { add("$parent > $it") }
                addAll(own)
            }.distinct().take(MAX_CHOICES)
            val choices = selectors.mapNotNull { selector ->
                if (selector.length > 240) return@mapNotNull null
                val matches = counts.getOrPut(selector) { doc.select(selector).toList() }
                if (matches.none { it === node } || matches.size !in 1..200) return@mapNotNull null
                if (target == Target.BODY && matches.size != 1) return@mapNotNull null
                Choice(selector, matches.size)
            }
            if (choices.isEmpty()) null else Node(
                node.normalName(), (node.parents().size - 2).coerceIn(0, 12),
                if (target == Target.IMAGE) node.attr("alt").take(100) else node.text().take(100),
                choices, if (target == Target.IMAGE) imageAttributes.filter { node.attr(it).isNotBlank() } else emptyList(),
            )
        }
        return Result(nodes, eligible.size > MAX_VISIBLE)
    }
}
