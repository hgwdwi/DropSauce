package org.koitharu.kotatsu.legado

import org.jsoup.nodes.Element

/**
 * The bounded subset of Legado detail initialization that selects an HTML container.
 * It changes the root of subsequent detail metadata/TOC rules, not the request URL.
 * It never executes JS, variables, regular expressions, or external requests.
 */
internal object LegadoDetailInit {
    private val idSelector = Regex("""id\.([A-Za-z_][A-Za-z0-9_-]{0,127})""")

    fun parse(raw: String): String {
        require(raw.length <= 160) { "Detail initialization exceeds size limit" }
        return requireNotNull(idSelector.matchEntire(raw.trim())) {
            "Only a single static detail container ID is supported"
        }.groupValues[1]
    }

    fun select(root: Any, raw: String): Element {
        val id = parse(raw)
        require(root is Element) { "Static detail container requires HTML" }
        val matches = root.getElementsByAttributeValue("id", id).filter { it.id() == id }
        require(matches.size == 1) { "Detail initialization requires exactly one matching container" }
        return matches.single()
    }
}
