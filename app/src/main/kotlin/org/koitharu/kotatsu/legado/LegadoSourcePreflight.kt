package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.jsoup.nodes.Element

/**
 * Offline Legado 3 source inspection, not a general AnalyzeRule implementation.
 * Only the supported static and restricted expression subset is accepted. No requests or credentials
 * are executed or used at this stage. Unknown rules remain in the original JSON.
 */
internal object LegadoSourcePreflight {

    private const val MAX_JSON_CHARS = 4 * 1024 * 1024
    private const val MAX_SOURCES = 2000

    data class Inspection(
        val name: String,
        val url: String,
        val enabled: Boolean,
        val issues: List<String>,
        val original: JsonObject,
        val inactiveFeatures: List<String> = emptyList(),
    ) {
        val supportedSubset: Boolean get() = issues.isEmpty()
    }

    private val required = linkedMapOf(
        "ruleSearch" to listOf("bookList", "name", "bookUrl"),
        "ruleToc" to listOf("chapterList", "chapterName", "chapterUrl"),
        "ruleContent" to listOf("content"),
    )
    private val optional = mapOf(
        "ruleSearch" to setOf("author", "intro", "lastChapter", "kind", "wordCount", "coverUrl"),
        "ruleBookInfo" to setOf("name", "author", "intro", "lastChapter", "kind", "wordCount", "coverUrl", "tocUrl"),
        "ruleToc" to setOf("nextTocUrl", "isVolume"),
        "ruleContent" to setOf("nextContentUrl", "replaceRegex"),
    )
    private val scriptFields = setOf(
        "jsLib", "loginUi", "loginCheckJs", "coverDecodeJs",
    )

    // These fields are never consulted by the current search/TOC/content path.
    // Preserve them verbatim for export; do not evaluate or enable their features.
    // bookUrlPattern is a direct-book URL recognition hint, not our network allowlist.
    // Direct URL recognition is not implemented. Never compile or execute this regex.
    private val inactiveFeatureFields = setOf(
        "exploreUrl", "exploreScreen", "ruleExplore", "ruleReview", "bookUrlPattern",
    )

    /**
     * Known non-runtime metadata only. Keep the raw value and explicitly report that
     * the feature is inactive. Never pass these fields to a rule evaluator.
     *
     * Image style is a presentation hint: the existing reader retains its own
     * layout and illustration policy. Unknown styles, unsupported init, dynamic rename, payment,
     * VIP and preprocessing hooks remain blocked.
     */
    private fun isInactiveOptionalMetadata(group: String, field: String, value: kotlinx.serialization.json.JsonElement): Boolean {
        val literal = value as? JsonPrimitive ?: return false
        if (!literal.isString) return false
        return when (group to field) {
            "ruleSearch" to "checkKeyWord",
            "ruleToc" to "updateTime" -> true
            "ruleContent" to "imageStyle" -> literal.content.lowercase(java.util.Locale.ROOT) in setOf("full", "default", "text")
            else -> false
        }
    }

    private fun present(item: JsonObject, field: String): Boolean =
        item[field]?.toString()?.let { it !in listOf("null", "\"\"", "{}", "[]") } == true

    fun inspect(input: String): List<Inspection> {
        require(input.length <= MAX_JSON_CHARS) { "Source JSON exceeds size limit" }
        val root = Json.parseToJsonElement(input.removePrefix("\uFEFF"))
        val entries = when (root) {
            is JsonObject -> listOf(root)
            is JsonArray -> root.mapIndexed { index, value ->
                requireNotNull(value as? JsonObject) { "Source $index is not an object" }
            }
            else -> error("Expected source object or array")
        }
        require(entries.size in 1..MAX_SOURCES) { "Invalid source count" }
        val seen = HashSet<String>()
        return entries.map { item ->
            val name = item.string("bookSourceName")
            val url = item.string("bookSourceUrl")
            val issues = ArrayList<String>()
            if (name.isBlank()) issues += "Missing bookSourceName"
            if (!httpUrl(url)) issues += "Invalid bookSourceUrl"
            if (!seen.add(url)) issues += "Duplicate bookSourceUrl"
            if (item["enabledCookieJar"]?.toString()?.let { it !in setOf("true", "false", "null") } == true) {
                issues += "Unsupported enabledCookieJar"
            }
            if (item.string("bookSourceType").ifBlank { "0" } != "0") issues += "Not a text novel source"
            if (LegadoMediaClassification.classify(item) == LegadoMediaClassification.Kind.MANGA_REVIEW) {
                issues += "Manga group requires separate adapter review"
            }
            if (runCatching { LegadoRequestRule.search(item, "test", 1) }.isFailure) {
                issues += "Unsupported searchUrl or request headers"
            }
            for (field in scriptFields) {
                if (present(item, field)) issues += "Unsupported $field"
            }
            if (runCatching { LegadoRequestRate.parse(item["concurrentRate"]) }.isFailure) {
                issues += "Unsupported concurrentRate"
            }
            val inactiveFeatures = inactiveFeatureFields.filter { present(item, it) }.toMutableList()
            val loginPolicy = runCatching { LegadoPublicLoginPolicy.parse(url, item["loginUrl"]) }
            if (loginPolicy.isFailure) issues += "Unsupported loginUrl"
            else if (loginPolicy.getOrNull() != null) inactiveFeatures += "loginUrl"
            for ((group, fields) in required) {
                val rules = item[group] as? JsonObject
                for (field in fields) {
                    val value = rules?.string(field).orEmpty()
                    if (value.isBlank()) issues += "Missing $group.$field"
                    else if (runCatching { LegadoStaticRule.parse(if (field == "chapterList") value.removePrefix("-") else value, field in setOf("bookList", "chapterList")) }.isFailure) {
                        issues += "Unsupported $group.$field"
                    }
                }
            }
            // Optional rule groups must not silently execute unsupported syntax.
            for (group in listOf("ruleSearch", "ruleBookInfo", "ruleToc", "ruleContent")) {
                val rules = item[group] as? JsonObject ?: continue
                for ((field, value) in rules) {
                    if (field in required[group].orEmpty()) continue
                    if (value.toString() in listOf("null", "\"\"")) continue
                    if (group == "ruleContent" && field == "title") {
                        if (value !is JsonPrimitive || !value.isString ||
                            runCatching { LegadoChapterTitle.parse(value.content) }.isFailure) {
                            issues += "Unsupported ruleContent.title"
                        }
                        continue
                    }
                    if (group == "ruleBookInfo" && field == "canReName") {
                        if (runCatching { LegadoDetailRenamePolicy.parse(value) }.isFailure) {
                            issues += "Unsupported ruleBookInfo.canReName"
                        }
                        continue
                    }
                    if (group == "ruleBookInfo" && field == "init") {
                        if (value !is JsonPrimitive || !value.isString ||
                            runCatching { LegadoDetailInit.parse(value.content) }.isFailure) {
                            issues += "Unsupported ruleBookInfo.init"
                        }
                        continue
                    }
                    if (isInactiveOptionalMetadata(group, field, value)) {
                        inactiveFeatures += "$group.$field"
                        continue
                    }
                    if (field in optional[group].orEmpty()) {
                        if (group == "ruleToc" && field == "isVolume") {
                            if (runCatching { LegadoVolumeRule.parse(rules.string(field)) }.isFailure) {
                                issues += "Unsupported $group.$field"
                            }
                            continue
                        }
                        if (field == "replaceRegex") {
                            if (runCatching { LegadoReplacement.parse(rules.string(field)) }.isFailure) issues += "Unsupported $group.$field"
                            continue
                        }
                        val parsed = runCatching { LegadoStaticRule.parse(rules.string(field), false) }.getOrNull()
                        val allowed = when (field) {
                            "tocUrl", "nextTocUrl", "nextContentUrl" -> setOf("href", "content", "text", "ownText", "textNodes")
                            "coverUrl" -> setOf("src", "href", "content", "data-src", "data-original")
                            else -> setOf("text", "html", "all", "content", "ownText", "textNodes", "title")
                        }
                        if (parsed == null || !parsed.extractions.all { it in allowed }) issues += "Unsupported $group.$field"
                    } else issues += "Optional rule not implemented: $group.$field"
                }
            }
            Inspection(name, url, item.string("enabled") != "false", issues, item, inactiveFeatures)
        }
    }

    private fun JsonObject.string(key: String): String =
        (get(key) as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun httpUrl(value: String): Boolean = runCatching {
        val url = LegadoUrl.parse(value)
        url.scheme in setOf("http", "https") &&
            url.host.isNotBlank() && url.username.isEmpty() && url.password.isEmpty()
    }.getOrDefault(false)

    internal data class CssRule(val selector: String, val extraction: String?) {
        fun elements(root: Element): List<Element> = root.select(selector)
        fun values(root: Element): List<String> = elements(root).map { element ->
            when (extraction) {
                "text" -> element.text()
                "html" -> element.html()
                null -> error("List rule cannot extract text")
                else -> element.attr(extraction)
            }
        }
    }

    internal fun parseRule(rule: String, list: Boolean): CssRule {
        require(rule.startsWith("@css:", ignoreCase = true)) { "Explicit CSS rule required" }
        val raw = rule.substring(5).trim()
        require(raw.length in 1..512)
        require(listOf("@js:", "<js>", "{{", "##", "&&", "||", "%%").none {
            raw.contains(it, ignoreCase = true)
        }) { "Composite or scripted rule unsupported" }
        val separator = raw.lastIndexOf('@')
        val selector = if (list) raw else raw.substring(0, separator.coerceAtLeast(0)).trim()
        val extraction = if (list) null else raw.substring(separator + 1).trim()
        require(selector.isNotBlank())
        if (!list) require(separator > 0 && extraction in setOf("text", "html", "href", "src", "content", "data-src", "data-original"))
        // Validate selector syntax against an inert DOM.
        org.jsoup.Jsoup.parse("").select(selector)
        return CssRule(selector, extraction)
    }
}
