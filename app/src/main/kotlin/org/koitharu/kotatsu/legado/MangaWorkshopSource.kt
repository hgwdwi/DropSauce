package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl
import org.jsoup.Jsoup
import org.jsoup.nodes.Element

/** Separate authoring format, not an installed native extension or a Legado novel. */
internal object MangaWorkshopSource {
    const val MAX_JSON = 16384
    const val MAX_PAGES = 200
    const val MAX_SEARCH_PAGE_NUMBER = 1000
    val template = """
        {
          "schemaVersion": 1,
          "media": "manga",
          "name": "My manga source",
          "baseUrl": "https://example.invalid/",
          "searchUrl": "/search?q={{key}}",
          "search": {"rows": ".book", "title": "a", "link": "a"},
          "chapters": {"rows": ".chapter", "title": "a", "link": "a"},
          "pages": {"selector": ".reader img", "attribute": "src"}
        }
    """.trimIndent()

    data class ListRules(val rows: String, val title: String, val link: String,
        val idAttribute: String? = null, val idEndpoint: String? = null, val idParameter: String? = null,
        val titleAttribute: String? = null, val idPathPrefix: String? = null, val idPathSuffix: String? = null)
    data class PageRules(val selector: String, val attribute: String)
    data class Source(val name: String, val base: HttpUrl, val searchUrl: String,
        val search: ListRules, val chapters: ListRules, val pages: PageRules)
    data class Item(val title: String, val url: String)
    data class Preview(val works: List<Item>, val chapters: List<Item>, val pages: List<String>)

    // Deliberately simple CSS: tag, class, ID, attribute presence and child/descendant
    // combinators, plus the exact a:has(img) predicate. No general pseudo-classes or scripts.
    private val atom = Regex("""(?:[A-Za-z][A-Za-z0-9_-]*)?(?:[.#][A-Za-z_][A-Za-z0-9_-]*|\[(?:href|src|data-src|data-original)\])*""")
    private const val CHAIN_PREFIX = "legado:"
    private val defaultStep = Regex("""(class|id|tag)\.([A-Za-z_][A-Za-z0-9_-]*)""")

    private fun chain(raw: String): List<String> {
        require(raw.startsWith(CHAIN_PREFIX) && raw.length in 1..240)
        val steps = raw.removePrefix(CHAIN_PREFIX).split('@')
        require(steps.size in 1..12)
        return steps.map {
            val match = defaultStep.matchEntire(it) ?: error("Unsupported static chain step")
            val (kind, value) = match.destructured
            when (kind) {
                "class" -> ".$value"
                "id" -> "#$value"
                else -> value
            }
        }
    }

    /**
     * Default Legado selection excludes each current node and preserves per-parent order,
     * including overlapping matches. Never flatten to CSS descendant combinators.
     */
    private fun select(root: Element, rule: String): List<Element> {
        if (!rule.startsWith(CHAIN_PREFIX)) return root.select(rule).toList()
        var current = listOf(root)
        for (step in chain(rule)) {
            val next = ArrayList<Element>()
            for (node in current) {
                for (match in node.select(step)) {
                    if (match === node) continue
                    require(next.size < MAX_PAGES) { "Static chain result exceeds limit" }
                    next.add(match)
                }
            }
            current = next
        }
        return current
    }

    private fun selector(raw: String): String {
        require(raw.length in 1..240)
        val value = raw.trim()
        if (value.startsWith(CHAIN_PREFIX)) {
            chain(value)
            return value
        }
        val parts = value.split(Regex("""\s*>\s*|\s+"""))
        require(parts.size in 1..12 && parts.all { it.isNotEmpty() && (atom.matches(it) || it == "a:has(img)") })
        Jsoup.parse("").select(value)
        return value
    }

    internal fun validatedListRules(rules: ListRules): ListRules {
        require(rules.titleAttribute == null || rules.titleAttribute in setOf("alt", "title"))
        require((rules.idAttribute == null) == (rules.idEndpoint == null) &&
            (rules.idEndpoint == null) == (rules.idParameter == null))
        require((rules.idPathPrefix == null) == (rules.idPathSuffix == null))
        rules.idAttribute?.let {
            require(it == "id" || it == "href" || it.matches(Regex("data-[a-z][a-z0-9_-]{0,47}")))
        }
        require((rules.idAttribute == "href") == (rules.idPathPrefix != null))
        rules.idPathPrefix?.let { prefix ->
            require(prefix.length in 1..200 && prefix.matches(Regex("/[A-Za-z0-9_/-]*")) && !prefix.contains("//"))
            require(prefix.split('/').none { it == "." || it == ".." })
            val suffix = requireNotNull(rules.idPathSuffix)
            require(suffix.length <= 32 && suffix.matches(Regex("[A-Za-z0-9_.-]*")))
        }
        return rules.copy(rows = selector(rules.rows), title = selector(rules.title), link = selector(rules.link))
    }

    internal fun validateIdEndpoint(base: HttpUrl, rules: ListRules): HttpUrl? {
        validatedListRules(rules)
        return rules.idEndpoint?.let { MangaIdQuery.endpoint(base, it, listOf(requireNotNull(rules.idParameter))) }
    }

    internal fun validatedPageRules(rules: PageRules): PageRules {
        require(rules.attribute in setOf("src", "data-src", "data-original"))
        return PageRules(selector(rules.selector), rules.attribute)
    }

    /** Reuse the restricted HTML extractors for explicitly configured mixed response stages. */
    internal fun mixedItems(base: HttpUrl, html: String, responseUrl: String, rules: ListRules,
                            allowEmpty: Boolean): List<Item> {
        require(base.isHttps)
        val carrier = parse(template).copy(base = base)
        return items(carrier, html, responseUrl, validatedListRules(rules), allowEmpty)
    }

    internal fun mixedPages(base: HttpUrl, html: String, responseUrl: String, rules: PageRules,
                            cdn: HttpUrl?): List<String> {
        require(base.isHttps)
        val carrier = parse(template).copy(base = base, pages = validatedPageRules(rules))
        return imagePages(carrier, html, responseUrl, cdn)
    }

    private fun objectWith(value: Any?, fields: Set<String>): JsonObject {
        val obj = value as? JsonObject ?: error("Expected object")
        require(obj.keys == fields)
        return obj
    }
    private fun JsonObject.string(key: String): String {
        val value = this[key] as? JsonPrimitive ?: error("Expected string")
        require(value.isString)
        return value.content
    }

    fun parse(raw: String): Source {
        require(raw.length in 1..MAX_JSON)
        var depth = 0
        var quoted = false
        var escaped = false
        for (c in raw) {
            if (quoted) {
                if (escaped) escaped = false
                else if (c == '\\') escaped = true
                else if (c == '"') quoted = false
            } else when (c) {
                '"' -> quoted = true
                '{', '[' -> { depth++; require(depth <= 2) }
                '}', ']' -> { depth--; require(depth >= 0) }
            }
        }
        require(depth == 0 && !quoted)
        val obj = objectWith(Json.parseToJsonElement(raw), setOf(
            "schemaVersion", "media", "name", "baseUrl", "searchUrl", "search", "chapters", "pages"))
        require(obj["schemaVersion"] == JsonPrimitive(1) && obj.string("media") == "manga")
        val name = obj.string("name")
        require(name.isNotBlank() && name.length <= 100 && name.none { it.isISOControl() })
        val base = LegadoUrl.parse(obj.string("baseUrl"))
        require(base.isHttps && base.encodedQuery == null && base.fragment == null)
        val search = obj.string("searchUrl")
        fun list(key: String): ListRules {
            val rules = obj[key] as? JsonObject ?: error("Expected list object")
            val required = setOf("rows", "title", "link")
            require(rules.keys == required || rules.keys == required + "titleAttribute")
            return validatedListRules(ListRules(rules.string("rows"), rules.string("title"), rules.string("link"),
                titleAttribute = if ("titleAttribute" in rules) rules.string("titleAttribute") else null))
        }
        val pages = objectWith(obj["pages"], setOf("selector", "attribute"))
        val attr = pages.string("attribute")
        require(attr in setOf("src", "data-src", "data-original"))
        val source = Source(name, base, search, list("search"), list("chapters"),
            PageRules(selector(pages.string("selector")), attr))
        searchUrl(source, "test")
        return source
    }

    fun supportsSearchPagination(source: Source): Boolean =
        "{{page}}" in source.searchUrl

    fun searchUrl(source: Source, query: String, pageNumber: Int = 1): String {
        require(query.isNotBlank() && query.length <= 256)
        require(pageNumber in 1..MAX_SEARCH_PAGE_NUMBER)
        require(source.searchUrl.length in 1..2048 && "{{key}}" in source.searchUrl &&
            !source.searchUrl.contains(Regex(",\\s*\\{")))
        val pageTokenCount = Regex(Regex.escape("{{page}}")).findAll(source.searchUrl).count()
        require(pageTokenCount <= 1) { "Only one page placeholder is supported" }
        require(pageTokenCount == 1 || pageNumber == 1) {
            "This source does not declare a page placeholder"
        }
        val expanded = source.searchUrl
            .replace("{{key}}", java.net.URLEncoder.encode(query, "UTF-8").replace("+", "%20"))
            .replace("{{page}}", pageNumber.toString())
        require(expanded.none { it == '{' || it == '}' || it == '<' || it == '>' || it == '\r' || it == '\n' })
        return target(source, source.base, expanded)
    }

    private fun target(source: Source, base: HttpUrl, raw: String): String {
        require(raw.isNotBlank() && !raw.trim().startsWith("#"))
        val url = LegadoUrl.resolve(base, raw) ?: error("Invalid URL")
        require(LegadoRedirectPolicy.isSameOrigin(source.base, url))
        return url.newBuilder().fragment(null).build().toString()
    }

    private fun document(html: String): Element {
        require(html.length in 1..SourceWorkshop.MAX_SAMPLE_CHARS)
        val doc = Jsoup.parse(html)
        require(doc.getAllElements().size <= 4000)
        doc.select("script,style,noscript,iframe,object,embed,form,template,[hidden]").remove()
        return doc
    }

    private fun items(source: Source, html: String, page: String, rules: ListRules, allowEmpty: Boolean = false): List<Item> {
        val base = LegadoUrl.parse(page)
        require(LegadoRedirectPolicy.isSameOrigin(source.base, base))
        val idEndpoint = validateIdEndpoint(source.base, rules)
        val rows = select(document(html), rules.rows)
        require(if (allowEmpty) rows.size in 0..MAX_PAGES else rows.size in 1..MAX_PAGES)
        val items = rows.map { row ->
            val titleNode = select(row, rules.title).singleOrNull() ?: error("Ambiguous title")
            val title = (rules.titleAttribute?.let { attribute ->
                require(attribute != "alt" || titleNode.normalName() == "img")
                require(titleNode.hasAttr(attribute))
                titleNode.attr(attribute)
            } ?: titleNode.text()).trim()
            require(title.length in 1..300)
            val link = select(row, rules.link).singleOrNull() ?: error("Ambiguous link")
            val url = if (idEndpoint == null) {
                require(link.normalName() == "a")
                target(source, base, link.attr("href"))
            } else {
                val attribute = requireNotNull(rules.idAttribute)
                require(link.hasAttr(attribute))
                val id = if (attribute == "href") {
                    require(link.normalName() == "a")
                    val href = link.attr(attribute)
                    require(href.isNotBlank() && href.none { it.isISOControl() || it == '\\' })
                    val resolved = LegadoUrl.resolve(base, href) ?: error("Invalid identifier link")
                    require(LegadoRedirectPolicy.isSameOrigin(source.base, resolved))
                    require(resolved.isHttps && resolved.username.isEmpty() && resolved.password.isEmpty() &&
                        resolved.encodedQuery == null && resolved.fragment == null)
                    val prefix = requireNotNull(rules.idPathPrefix)
                    val suffix = requireNotNull(rules.idPathSuffix)
                    val path = resolved.encodedPath
                    require(path.startsWith(prefix) && path.endsWith(suffix) && path.length > prefix.length + suffix.length)
                    path.substring(prefix.length, path.length - suffix.length)
                } else link.attr(attribute)
                MangaIdQuery.build(idEndpoint, listOf(requireNotNull(rules.idParameter) to id))
            }
            Item(title, url)
        }
        require(items.map { it.url }.distinct().size == items.size)
        return items
    }

    fun searchItems(source: Source, html: String, page: String): List<Item> =
        items(source, html, page, source.search, allowEmpty = true)

    fun chapterItems(source: Source, html: String, page: String): List<Item> =
        items(source, html, page, source.chapters)

    /** A single optional image-only origin must be explicitly provided, never inferred from HTML. */
    fun cdnOrigin(raw: String): HttpUrl? {
        if (raw.isBlank()) return null
        val url = LegadoUrl.parse(raw)
        require(url.isHttps && url.encodedPath == "/" && url.encodedQuery == null && url.fragment == null)
        return url
    }

    fun imageTarget(source: Source, chapter: HttpUrl, raw: String, cdn: HttpUrl? = null): String {
        require(LegadoRedirectPolicy.isSameOrigin(source.base, chapter))
        require(raw.isNotBlank() && !raw.trim().startsWith("#"))
        val url = LegadoUrl.resolve(chapter, raw) ?: error("Invalid image URL")
        require(url.isHttps && (LegadoRedirectPolicy.isSameOrigin(source.base, url) ||
            (cdn != null && LegadoRedirectPolicy.isSameOrigin(cdn, url))))
        return url.newBuilder().fragment(null).build().toString()
    }

    fun imagePages(source: Source, html: String, chapterUrl: String, cdn: HttpUrl? = null): List<String> {
        val pageBase = LegadoUrl.parse(chapterUrl)
        require(LegadoRedirectPolicy.isSameOrigin(source.base, pageBase))
        val images = select(document(html), source.pages.selector)
        require(images.size in 1..MAX_PAGES)
        val urls = images.map {
            require(it.normalName() == "img")
            imageTarget(source, pageBase, it.attr(source.pages.attribute), cdn)
        }
        require(urls.distinct().size == urls.size) { "Duplicate page links" }
        return urls
    }

    fun preview(raw: String, searchHtml: String, chapterListHtml: String, pagesHtml: String, cdn: HttpUrl? = null): Preview {
        val source = parse(raw)
        val works = items(source, searchHtml, searchUrl(source, "test"), source.search)
        val chapters = items(source, chapterListHtml, works.first().url, source.chapters)
        val urls = imagePages(source, pagesHtml, chapters.first().url, cdn)
        return Preview(works, chapters, urls)
    }
}
