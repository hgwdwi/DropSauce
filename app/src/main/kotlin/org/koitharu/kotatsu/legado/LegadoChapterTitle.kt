package org.koitharu.kotatsu.legado

import org.jsoup.Jsoup
import org.jsoup.nodes.Comment
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

/**
 * Exact static chapter-title subset used by the observed source exports.
 * This is a plain-text presentation hint, not a chapter identity or URL rule.
 */
internal object LegadoChapterTitle {
    private val pattern = Regex("""id\.([A-Za-z_][A-Za-z0-9_-]{0,127})(?:@(h[1-6]))?@text""")
    private val headings = setOf("h1", "h2", "h3", "h4", "h5", "h6")

    data class Selector(val id: String, val heading: String?)

    fun parse(raw: String): Selector {
        require(raw.length <= 160) { "Chapter title rule exceeds size limit" }
        val match = requireNotNull(pattern.matchEntire(raw.trim())) { "Unsupported static chapter title rule" }
        return Selector(match.groupValues[1], match.groupValues[2].ifEmpty { null })
    }

    fun extract(root: Any, raw: String): String? {
        val selector = parse(raw)
        if (root !is Element) return null
        val container = root.getElementsByAttributeValue("id", selector.id)
            .filter { it.id() == selector.id }.singleOrNull() ?: return null
        val element = selector.heading?.let { container.getElementsByTag(it).singleOrNull() ?: return null } ?: container
        return element.text().takeIf { it.isNotBlank() && it.length <= 2000 && it.none(Char::isISOControl) }
    }

    private fun firstMeaningful(root: Element): Node? = root.childNodes().firstOrNull {
        it !is Comment && !(it is TextNode && it.isBlank)
    }

    /**
     * Remove only one unambiguous leading heading equal to the first-page title.
     * Never remove arbitrary paragraphs, images, or page-specific subtitles.
     */
    fun stripLeadingDuplicate(html: String, title: String?): String {
        if (title == null) return html
        val document = Jsoup.parseBodyFragment(html)
        document.outputSettings().prettyPrint(false)
        var node = firstMeaningful(document.body())
        while (node is Element && node.normalName() in setOf("div", "span")) {
            node = firstMeaningful(node)
        }
        if (node !is Element || node.normalName() !in headings ||
            node.text() != title || node.select("img").isNotEmpty()) return html
        node.remove()
        return document.body().html()
    }

    fun hasReadableBody(html: String, preserveIllustrations: Boolean): Boolean {
        val body = Jsoup.parseBodyFragment(html).body()
        return body.text().isNotBlank() || (preserveIllustrations && body.select("img[src]").isNotEmpty())
    }

    /** Keep the directory title as the reader header; insert a differing body title once. */
    fun decorate(html: String, title: String?, directoryTitle: String): String {
        if (title == null || title == directoryTitle.trim()) return html
        return Element("h1").text(title).outerHtml() + "\n" + html
    }
}
