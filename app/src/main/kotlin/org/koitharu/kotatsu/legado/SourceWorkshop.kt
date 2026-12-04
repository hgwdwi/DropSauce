package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.jsoup.Jsoup

/** Authoring subset deliberately narrower than the existing import engine. No network or scripts. */
internal object SourceWorkshop {
    const val MAX_RULE_CHARS = 32768
    const val MAX_SAMPLE_CHARS = 65536
    val template = """
        {
          "bookSourceName": "My novel source",
          "bookSourceUrl": "https://example.invalid/",
          "bookSourceType": 0,
          "enabled": true,
          "searchUrl": "/search?q={{key}}",
          "ruleSearch": {
            "bookList": "@css:.book",
            "name": "@css:a@text",
            "bookUrl": "@css:a@href",
            "author": "@css:.author@text"
          },
          "ruleToc": {
            "chapterList": "@css:.chapter",
            "chapterName": "@css:a@text",
            "chapterUrl": "@css:a@href"
          },
          "ruleContent": {
            "content": "@css:#content@html"
          }
        }
    """.trimIndent()

    private val allowedGroups = mapOf(
        "ruleSearch" to setOf("bookList", "name", "bookUrl", "author", "intro", "kind", "lastChapter", "coverUrl"),
        "ruleToc" to setOf("chapterList", "chapterName", "chapterUrl"),
        "ruleContent" to setOf("content"),
    )
    private val rootFields = setOf("bookSourceName", "bookSourceUrl", "bookSourceType", "enabled", "searchUrl")

    fun validate(raw: String): LegadoSourcePreflight.Inspection {
        require(raw.length in 1..MAX_RULE_CHARS)
        // The workshop accepts a flat object with one level of rule objects only.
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
        val objectValue = Json.parseToJsonElement(raw) as? JsonObject ?: error("Expected a source object")
        require(objectValue.keys.all { it in rootFields || it in allowedGroups })
        require(objectValue.filterKeys { it in rootFields }.values.all { it is JsonPrimitive })
        val source = LegadoSourcePreflight.inspect(objectValue.toString()).single()
        require(source.name.length in 1..100 && source.enabled && source.supportedSubset)
        val base = LegadoUrl.parse(source.url)
        require(base.scheme == "https" && base.encodedQuery == null && base.fragment == null &&
            base.username.isEmpty() && base.password.isEmpty())
        val search = (objectValue["searchUrl"] as? JsonPrimitive)?.content ?: error("Missing search URL")
        require(search.contains("{{key}}") && !search.contains(Regex(",\\s*\\{")))
        val request = LegadoRequestRule.search(objectValue, "test", 1)
        require(request.method == "GET" && request.headers.isEmpty())
        for ((group, keys) in allowedGroups) {
            val rules = objectValue[group] as? JsonObject ?: error("Missing rules")
            require(rules.keys.all { it in keys })
            for ((field, value) in rules) {
                require(value is JsonPrimitive && value.isString)
                val list = field == "bookList" || field == "chapterList"
                require(listOf("@get:", "@put:", "@ajax:", "@js:", "<js", "javascript:").none {
                    value.content.contains(it, ignoreCase = true)
                })
                val parsed = LegadoSourcePreflight.parseRule(value.content, list)
                if (field == "coverUrl") {
                    require(parsed.extraction in setOf("src", "data-src", "data-original"))
                    continue
                }
                require(list || parsed.extraction == when (field) {
                    "bookUrl", "chapterUrl" -> "href"
                    "content" -> "html"
                    else -> "text"
                })
            }
        }
        return source
    }

    fun canSave(source: LegadoSourcePreflight.Inspection): Boolean =
        LegadoUrl.parse(source.url).host != "example.invalid" &&
            !LegadoUrl.parse(source.url).host.endsWith(".example.invalid")

    /** Export an inert, re-importable Legado draft. Validation never executes requests. */
    fun exportDraft(raw: String): String {
        val source = validate(raw)
        require(canSave(source)) { "Replace example host before export" }
        val disabled = JsonObject(source.original + ("enabled" to JsonPrimitive(false)))
        return kotlinx.serialization.json.JsonArray(listOf(disabled)).toString()
    }

    data class FixtureResult(val books: Int, val chapters: Int, val title: String, val preview: String,
        val author: String? = null, val intro: String? = null, val kind: String? = null,
        val lastChapter: String? = null, val hasCover: Boolean = false)

    /** Supplied HTML only, never fetches the extracted URLs. Tests the first valid result path. */
    fun test(raw: String, searchHtml: String, tocHtml: String, chapterHtml: String, live: WorkshopLiveSamples.Path? = null): FixtureResult {
        require(listOf(searchHtml, tocHtml, chapterHtml).all { it.length in 1..MAX_SAMPLE_CHARS })
        val reader = LegadoCssReader(validate(raw))
        val searchUrl = reader.searchUrl(live?.query ?: "test")
        require(live == null || searchUrl == live.search) { "Search URL changed" }
        val books = reader.searchResults(searchHtml, searchUrl, maxResults = 50)
        val first = (if (live == null) books.firstOrNull() else books.singleOrNull { it.url == live.toc })
            ?: error("Expected book not found")
        val details = reader.details(first, tocHtml, first.url)
        require(live == null || details.tocUrl == live.toc) { "Directory URL mismatch" }
        val chapters = reader.chapters(tocHtml, details.tocUrl, details.book.variables)
        val chapter = (if (live == null) chapters.firstOrNull() else chapters.singleOrNull { it.url == live.chapter })
            ?: error("Expected chapter not found")
        val preview = Jsoup.parseBodyFragment(reader.chapterHtml(chapterHtml, chapter.url, chapter.variables)).text()
        val book = details.book
        return FixtureResult(books.size, chapters.size, book.title.take(120), preview.take(500),
            book.author?.take(120), book.intro?.take(300), book.kind?.take(120),
            book.lastChapter?.take(120), book.coverUrl != null)
    }
}
