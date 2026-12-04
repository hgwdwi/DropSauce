package org.koitharu.kotatsu.legado

import org.jsoup.Jsoup
import org.jsoup.nodes.Element

/** Local suggestions, not an origin grant or a proof of live availability. */
internal object WorkshopRelativeFields {
    enum class Kind { TITLE, LINK, AUTHOR }
    data class Choice(val selector: String, val attribute: String?, val examples: List<String>)
    data class Result(val rows: Int, val choices: List<Choice>)
    private val identifier = Regex("[A-Za-z_][A-Za-z0-9_-]{0,63}")
    private const val MAX_CANDIDATES = 64
    private const val MAX_CHOICES = 12

    private fun atoms(node: Element): List<String> {
        val tag = node.normalName()
        if (!identifier.matches(tag)) return emptyList()
        return buildList {
            node.classNames().filter(identifier::matches).sorted().take(3).forEach { add("$tag.$it") }
            add(tag)
            node.id().takeIf(identifier::matches)?.let { add("#$it") }
        }
    }

    fun inspect(raw: String, rowsSelector: String, baseUrl: String, kind: Kind, manga: Boolean): Result {
        require(raw.length in 1..SourceWorkshop.MAX_SAMPLE_CHARS &&
            raw.toByteArray(Charsets.UTF_8).size <= SourceWorkshop.MAX_SAMPLE_CHARS)
        val base = LegadoUrl.parse(baseUrl)
        require(base.isHttps && base.username.isEmpty() && base.password.isEmpty())
        // Restrict this helper to simple CSS shared by both engines.
        require(!rowsSelector.startsWith("legado:"))
        val rowsRule = MangaWorkshopSource.validatedListRules(
            MangaWorkshopSource.ListRules(rowsSelector, "a", "a")).rows
        val doc = Jsoup.parse(raw)
        require(doc.getAllElements().size <= 4000)
        doc.select("script,style,noscript,iframe,object,embed,form,template,[hidden]").remove()
        val rows = doc.select(rowsRule).toList()
        require(rows.size in 1..MangaWorkshopSource.MAX_PAGES)
        // Nested rows can mix the same result into multiple items.
        require(rows.none { row -> row.parents().any { parent -> rows.any { it === parent } } })
        val first = rows.first()
        val candidates = linkedSetOf<String>()
        for (node in first.getAllElements()) {
            val useful = when (kind) {
                Kind.LINK -> node.normalName() == "a" && node.hasAttr("href")
                else -> node.text().isNotBlank() || (manga && kind == Kind.TITLE &&
                    (node.hasAttr("title") || node.normalName() == "img" && node.hasAttr("alt")))
            }
            if (!useful) continue
            val own = atoms(node)
            val parent = node.parent()?.takeUnless { it === first || node === first }
                ?.let(::atoms)?.firstOrNull { '.' in it || it.startsWith("#") }
            for (selector in own) {
                if (candidates.size < MAX_CANDIDATES) candidates.add(selector)
                if (parent != null && candidates.size < MAX_CANDIDATES) candidates.add("$parent > $selector")
            }
            if (candidates.size >= MAX_CANDIDATES) break
        }
        val choices = ArrayList<Choice>()
        for (selector in candidates) {
            val selected = rows.map { it.select(selector).singleOrNull() }
            if (selected.any { it == null }) continue
            val nodes = selected.filterNotNull()
            val attrs: List<String?> = when (kind) {
                Kind.LINK -> listOf("href")
                Kind.TITLE -> if (manga) listOf(null, "alt", "title") else listOf(null)
                Kind.AUTHOR -> listOf(null)
            }
            for (attribute in attrs) {
                val values = nodes.map { node ->
                    when {
                        attribute == "href" && node.normalName() != "a" -> ""
                        attribute == "alt" && node.normalName() != "img" -> ""
                        attribute != null -> node.attr(attribute).trim()
                        else -> node.text().trim()
                    }
                }
                if (values.any { it.isBlank() || it.any(Char::isISOControl) }) continue
                if (kind == Kind.LINK) {
                    val links = values.map { value ->
                        if (value.length > 4096 || value.startsWith("#")) null
                        else LegadoUrl.resolve(base, value)?.takeIf { it.isHttps &&
                            it.username.isEmpty() && it.password.isEmpty() &&
                            LegadoRedirectPolicy.isSameOrigin(base, it) }
                            ?.newBuilder()?.fragment(null)?.build()?.toString()
                    }
                    if (links.any { it == null } || links.distinct().size != rows.size) continue
                } else if (values.any { it.length > 300 }) continue
                // Do not show raw link values (which may contain private query parameters).
                val examples = if (kind == Kind.LINK) emptyList() else values.take(3).map { it.take(100) }
                choices.add(Choice(selector, attribute, examples))
            }
        }
        val sorted = choices.sortedWith(compareByDescending<Choice> {
            kind == Kind.AUTHOR && ("author" in it.selector.lowercase(java.util.Locale.ROOT))
        }.thenByDescending { '.' in it.selector }.thenBy { it.selector.length })
        return Result(rows.size, sorted.take(MAX_CHOICES))
    }
}
