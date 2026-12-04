package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Offline, explicit conversion of a tiny static Legado manga subset to Workshop JSON.
 * Produces a review candidate only: no registry write, enabling, or network access.
 * Unknown nonempty fields are blockers rather than silently discarded behavior.
 */
internal object LegadoStaticMangaConverter {
    private val metadata = setOf("bookSourceName", "bookSourceUrl", "bookSourceType",
        "bookSourceGroup", "bookSourceComment", "enabled", "enabledExplore",
        "customOrder", "weight", "lastUpdateTime", "respondTime")
    private val groups = setOf("ruleSearch", "ruleToc", "ruleContent")
    private val query = Regex("""/[A-Za-z0-9_/-]*\?[A-Za-z][A-Za-z0-9_-]{0,47}=\{\{key\}\}""")

    private fun empty(value: Any?): Boolean = value == null || value == JsonNull ||
        value == JsonPrimitive("") || value == JsonObject(emptyMap())

    // The independent Workshop client does not store cookies. Only explicit boolean false
    // is equivalent; true, null and strings must not silently lose session behavior.
    private fun cookieCompatible(item: JsonObject): Boolean =
        !item.containsKey("enabledCookieJar") || item["enabledCookieJar"] == JsonPrimitive(false)

    private fun JsonObject.literal(key: String): String {
        val value = this[key] as? JsonPrimitive ?: error("Missing literal $key")
        require(value.isString) { "Expected literal $key" }
        return value.content
    }

    private fun JsonObject.group(key: String, allowed: Set<String>): JsonObject {
        val group = this[key] as? JsonObject ?: error("Missing $key")
        require(group.all { (field, value) -> field in allowed || empty(value) }) {
            "Unsupported extra rule in $key"
        }
        return group
    }

    private val defaultStep = Regex("""(class|id|tag)\.([A-Za-z_][A-Za-z0-9_-]*)""")

    private fun css(raw: String, extraction: String? = null): String {
        require(raw.length in 1..2048)
        val explicit = raw.startsWith("@css:")
        val body = raw.removePrefix("@css:")
        val selector = if (extraction == null) body else {
            val suffix = "@$extraction"
            require(body.endsWith(suffix)) { "Unexpected extraction" }
            body.removeSuffix(suffix)
        }
        // Default selectors exclude the current node even for one step.
        // Keep the chain explicit instead of translating it to CSS.
        if (!explicit) {
            val path = selector.removePrefix("@@")
            val steps = path.split('@')
            if (steps.size in 1..12 && steps.all { defaultStep.matches(it) }) {
                return "legado:$path"
            }
            require(!listOf("class.", "id.", "tag.", "text.", "children", "legado:", "@@").any {
                selector.startsWith(it)
            }) { "Unsupported default selector chain" }
        }
        require(!selector.startsWith("legado:")) { "Explicit chain syntax belongs to Workshop JSON" }
        require('@' !in selector)
        return selector
    }

    private fun titleRule(raw: String): Pair<String, String?> {
        val extraction = listOf("text", "alt", "title").singleOrNull { raw.endsWith("@$it") }
            ?: error("Unsupported title extraction")
        return css(raw, extraction) to extraction.takeUnless { it == "text" }
    }

    private fun listFields(rows: String, title: String, link: String): JsonObject {
        val (selector, attribute) = titleRule(title)
        val rules = fields("rows" to css(rows), "title" to selector, "link" to css(link, "href"))
        return if (attribute == null) rules else JsonObject(rules + ("titleAttribute" to JsonPrimitive(attribute)))
    }

    private fun fields(vararg values: Pair<String, String>) =
        JsonObject(values.associate { (key, value) -> key to JsonPrimitive(value) })

    /**
     * Redacted diagnostics: fixed codes only, no exception messages or source strings.
     * Final eligibility always comes from the production converter.
     */
    fun blockers(item: JsonObject): List<String> {
        if (runCatching { convert(item) }.isSuccess) return emptyList()
        val issues = mutableListOf<String>()
        fun check(code: String, action: () -> Unit) {
            if (runCatching(action).isFailure) issues += code
        }
        if (LegadoMediaClassification.classify(item) != LegadoMediaClassification.Kind.MANGA) {
            issues += "media.explicit_type"
        }
        if (!cookieCompatible(item)) issues += "source.enabledCookieJar"
        val knownExtra = setOf("header", "loginUrl", "loginUi", "loginCheckJs", "jsLib",
            "coverDecodeJs", "concurrentRate", "exploreUrl", "ruleExplore", "ruleBookInfo", "bookUrlPattern")
        knownExtra.sorted().forEach { field ->
            if (!empty(item[field])) issues += "source.$field"
        }
        if (item.any { (key, value) -> key !in metadata && key !in groups &&
                key != "searchUrl" && key != "enabledCookieJar" && key !in knownExtra && !empty(value) }) {
            issues += "source.extra"
        }
        check("source.name") {
            val name = item.literal("bookSourceName")
            require(name.isNotBlank() && name.length <= 100 && name.none { it.isISOControl() })
        }
        check("source.base_url") {
            val base = LegadoUrl.parse(item.literal("bookSourceUrl"))
            require(base.isHttps && base.encodedPath == "/" && base.encodedQuery == null &&
                base.fragment == null && base.username.isEmpty() && base.password.isEmpty())
        }
        check("search.request") {
            require(query.matches(item.literal("searchUrl")))
        }

        fun listStage(stage: String, key: String, rows: String, title: String, link: String) {
            val obj = item[key] as? JsonObject
            if (obj == null) {
                issues += "$stage.group"
                return
            }
            if (obj.any { (field, value) -> field !in setOf(rows, title, link) && !empty(value) }) {
                issues += "$stage.extra"
            }
            fun selector(field: String, extraction: String?, code: String) {
                check("$stage.$code") {
                    val value = css(obj.literal(field), extraction)
                    // All three positions use the same restricted selector validator.
                    MangaWorkshopSource.validatedListRules(MangaWorkshopSource.ListRules(value, "a", "a"))
                }
            }
            selector(rows, null, "rows")
            check("$stage.title") {
                val (value, attribute) = titleRule(obj.literal(title))
                MangaWorkshopSource.validatedListRules(MangaWorkshopSource.ListRules("a", value, "a", titleAttribute = attribute))
            }
            selector(link, "href", "link")
        }
        listStage("search", "ruleSearch", "bookList", "name", "bookUrl")
        listStage("chapters", "ruleToc", "chapterList", "chapterName", "chapterUrl")
        val pages = item["ruleContent"] as? JsonObject
        if (pages == null) {
            issues += "pages.group"
        } else {
            if (pages.any { (field, value) -> field != "content" && !empty(value) }) issues += "pages.extra"
            check("pages.image_rule") {
                val raw = pages.literal("content")
                val attr = listOf("src", "data-src", "data-original").singleOrNull { raw.endsWith("@$it") }
                    ?: error("Explicit image attribute required")
                MangaWorkshopSource.validatedPageRules(MangaWorkshopSource.PageRules(css(raw, attr), attr))
            }
        }
        return issues.ifEmpty { listOf("candidate.production_validation") }
    }

    fun convert(item: JsonObject): String {
        require(LegadoMediaClassification.classify(item) == LegadoMediaClassification.Kind.MANGA) {
            "Explicit manga type required"
        }
        require(cookieCompatible(item)) { "Cookie behavior cannot be preserved" }
        require(item.all { (key, value) -> key in metadata || key in groups ||
            key == "searchUrl" || key == "enabledCookieJar" || empty(value) }) { "Unsupported source field" }
        val base = LegadoUrl.parse(item.literal("bookSourceUrl"))
        require(base.isHttps && base.encodedPath == "/" && base.encodedQuery == null &&
            base.fragment == null && base.username.isEmpty() && base.password.isEmpty())
        val searchUrl = item.literal("searchUrl")
        require(query.matches(searchUrl)) { "Unsupported search request" }
        val search = item.group("ruleSearch", setOf("bookList", "name", "bookUrl"))
        val toc = item.group("ruleToc", setOf("chapterList", "chapterName", "chapterUrl"))
        val content = item.group("ruleContent", setOf("content"))
        val imageRule = content.literal("content")
        val attribute = listOf("src", "data-src", "data-original").singleOrNull {
            imageRule.endsWith("@$it")
        } ?: error("Explicit image attribute required")

        val candidate = JsonObject(mapOf(
            "schemaVersion" to JsonPrimitive(1),
            "media" to JsonPrimitive("manga"),
            "name" to JsonPrimitive(item.literal("bookSourceName")),
            "baseUrl" to JsonPrimitive(base.toString()),
            "searchUrl" to JsonPrimitive(searchUrl),
            "search" to listFields(search.literal("bookList"), search.literal("name"), search.literal("bookUrl")),
            "chapters" to listFields(toc.literal("chapterList"), toc.literal("chapterName"), toc.literal("chapterUrl")),
            "pages" to fields("selector" to css(imageRule, attribute), "attribute" to attribute),
        )).toString()
        // Use the production parser, including its strict selector/origin constraints.
        MangaWorkshopSource.parse(candidate)
        return candidate
    }
}
