package org.koitharu.kotatsu.legado

import okhttp3.HttpUrl
import org.jsoup.Jsoup
import org.jsoup.nodes.Element

/** Offline structural heuristics only. Never render HTML, evaluate scripts or contact a website. */
internal object WorkshopHtmlAnalyzer {
    data class ListCandidate(val rows: String, val title: String, val link: String,
        val count: Int, val examples: List<String>)
    data class ContentCandidate(val selector: String, val characters: Int, val paragraphs: Int, val preview: String)
    private const val MAX_NODES = 4000
    private const val MAX_SELECTORS = 80
    private const val MAX_CANDIDATES = 8
    private val identifier = Regex("[A-Za-z_][A-Za-z0-9_-]{0,63}")
    private val containers = setOf("div", "li", "article", "section", "tr", "dd", "dt", "p")
    private val excluded = "script,style,noscript,iframe,object,embed,form,nav,header,footer,aside,template,[hidden]"
    private val proseNames = setOf("content", "chapter", "article", "novel", "text", "body", "read")

    private fun document(raw: String): Element {
        require(raw.length in 1..SourceWorkshop.MAX_SAMPLE_CHARS) { "Sample length limit" }
        val doc = Jsoup.parse(raw)
        require(doc.getAllElements().size <= MAX_NODES) { "Sample DOM limit" }
        doc.select(excluded).remove()
        return doc
    }

    private fun selectors(node: Element): List<String> = buildList {
        val tag = node.normalName()
        if (!identifier.matches(tag)) return@buildList
        node.id().takeIf(identifier::matches)?.let { add("#$it") }
        node.classNames().filter(identifier::matches).take(3).forEach { add("$tag.$it") }
        add(tag)
    }

    private fun target(base: HttpUrl, raw: String): String? {
        if (raw.isBlank() || raw.trim().startsWith("#")) return null
        val resolved = LegadoUrl.resolve(base, raw) ?: return null
        if (!LegadoRedirectPolicy.isSameOrigin(base, resolved)) return null
        return resolved.newBuilder().fragment(null).build().toString()
    }

    fun lists(raw: String, baseUrl: String): List<ListCandidate> {
        val base = LegadoUrl.parse(baseUrl)
        require(base.isHttps)
        val doc = document(raw)
        val candidates = linkedSetOf<String>()
        for (parent in doc.getAllElements()) {
            val children = parent.children().filter { it.normalName() in containers }
            if (children.size < 2) continue
            val repeated = children.flatMap { selectors(it).filterNot { s -> s.startsWith("#") } }
                .groupingBy { it }.eachCount().filterValues { it >= 2 }.keys
            val scope = selectors(parent).firstOrNull { it.startsWith("#") }
                ?: selectors(parent).firstOrNull { "." in it }
            for (row in repeated) {
                if (scope != null) candidates += "$scope > $row"
                candidates += row
                if (candidates.size >= MAX_SELECTORS) break
            }
            if (candidates.size >= MAX_SELECTORS) break
        }
        val output = ArrayList<ListCandidate>()
        for (selector in candidates.take(MAX_SELECTORS)) {
            val rows = doc.select(selector)
            if (rows.size !in 2..200) continue
            val first = rows.first() ?: continue
            val links = first.select("a[href]").take(8)
            val fields = links.flatMap { selectors(it).filter { s -> !s.startsWith("#") } }
                .distinct().take(8)
            for (field in fields) {
                val urls = ArrayList<String>()
                val names = ArrayList<String>()
                var valid = true
                for (row in rows) {
                    val anchor = row.select(field).singleOrNull()
                    val name = anchor?.text()?.trim().orEmpty()
                    val url = anchor?.let { target(base, it.attr("href")) }
                    if (url == null || name.length !in 1..200) { valid = false; break }
                    urls += url
                    names += name
                }
                if (!valid || urls.distinct().size != rows.size) continue
                output += ListCandidate(selector, field, field, rows.size, names.take(3))
                break
            }
        }
        return output.sortedWith(compareByDescending<ListCandidate> { it.count }
            .thenByDescending { it.rows.contains(" > ") }.thenByDescending { "." in it.rows })
            .distinctBy { it.rows to it.link }.take(MAX_CANDIDATES)
    }

    fun content(raw: String): List<ContentCandidate> {
        val doc = document(raw)
        val candidates = linkedSetOf<String>()
        for (node in doc.select("main,article,section,div")) {
            for (selector in selectors(node)) {
                if (selector.startsWith("#") || "." in selector || selector in setOf("main", "article")) {
                    candidates += selector
                }
                if (candidates.size >= MAX_SELECTORS) break
            }
            if (candidates.size >= MAX_SELECTORS) break
        }
        return candidates.mapNotNull { selector ->
            val node = doc.select(selector).singleOrNull() ?: return@mapNotNull null
            val text = node.text().trim()
            val paragraphs = node.select("p").count { it.text().isNotBlank() }
            if (text.length < 40 || paragraphs == 0) return@mapNotNull null
            val linkText = node.select("a").sumOf { it.text().length }
            if (linkText * 4 > text.length) return@mapNotNull null
            ContentCandidate(selector, text.length, paragraphs, text.take(160))
        }.sortedWith(compareByDescending<ContentCandidate> {
            val name = it.selector.lowercase(java.util.Locale.ROOT)
            proseNames.any { token -> token in name }
        }.thenByDescending { it.paragraphs }.thenByDescending { it.characters })
            .take(MAX_CANDIDATES)
    }
}
