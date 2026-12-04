package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.*
import org.jsoup.Jsoup

/** Offline authoring for explicit JSON property paths and known endpoints. */
internal object NovelApiWizard {
    private val property = Regex("[A-Za-z_][A-Za-z0-9_-]{0,63}")
    private val endpointPath = Regex("/[A-Za-z0-9_./~-]*")

    private fun path(raw: String, rows: Boolean = false): String {
        if (raw == "$") {
            require(rows)
            return "$[*]"
        }
        val names = raw.split('.')
        require(raw.length in 1..480 && names.size in 1..12 && names.all(property::matches))
        return "$." + raw + if (rows) "[*]" else ""
    }

    data class Form(
        val name: String = "",
        val base: String = "",
        val endpoint: String = "",
        val parameter: String = "q",
        val mode: String = "query",
        val pageParameter: String = "",
        val searchRows: String = "",
        val searchTitle: String = "",
        val searchLink: String = "",
        val searchAuthor: String = "",
        val detailToc: String = "",
        val detailIntro: String = "",
        val tocRows: String = "",
        val tocTitle: String = "",
        val tocLink: String = "",
        val nextToc: String = "",
        val body: String = "",
        val nextBody: String = "",
    ) {
        fun generate(): String {
            require(name.isNotBlank() && name.length <= 100 && name.none { it.isISOControl() })
            val origin = LegadoUrl.parse(base)
            require(origin.isHttps && origin.username.isEmpty() && origin.password.isEmpty() &&
                origin.encodedQuery == null && origin.fragment == null &&
                origin.host != "example.invalid" && !origin.host.endsWith(".example.invalid"))
            require(endpoint.length in 1..2048 && endpointPath.matches(endpoint) &&
                !endpoint.startsWith("//") && endpoint.split('/').none { it == "." || it == ".." })
            require(property.matches(parameter))
            require(pageParameter.isEmpty() || (property.matches(pageParameter) && pageParameter != parameter))
            val params = "$parameter={{key}}" + if (pageParameter.isBlank()) "" else "&$pageParameter={{page}}"
            val searchUrl = when (mode) {
                "query" -> "$endpoint?$params"
                "form" -> endpoint + "," + buildJsonObject {
                    put("method", "POST"); put("body", params)
                }.toString()
                else -> error("Unsupported search mode")
            }
            val item = buildJsonObject {
                put("bookSourceName", name)
                put("bookSourceUrl", origin.toString())
                put("bookSourceType", 0)
                put("enabled", false)
                put("searchUrl", searchUrl)
                put("ruleSearch", buildJsonObject {
                    put("bookList", path(searchRows, true))
                    put("name", path(searchTitle))
                    put("bookUrl", path(searchLink))
                    if (searchAuthor.isNotBlank()) put("author", path(searchAuthor))
                })
                if (detailToc.isNotBlank() || detailIntro.isNotBlank()) put("ruleBookInfo", buildJsonObject {
                    if (detailToc.isNotBlank()) put("tocUrl", path(detailToc))
                    if (detailIntro.isNotBlank()) put("intro", path(detailIntro))
                })
                put("ruleToc", buildJsonObject {
                    put("chapterList", path(tocRows, true))
                    put("chapterName", path(tocTitle))
                    put("chapterUrl", path(tocLink))
                    if (nextToc.isNotBlank()) put("nextTocUrl", path(nextToc))
                })
                put("ruleContent", buildJsonObject {
                    put("content", path(body))
                    if (nextBody.isNotBlank()) put("nextContentUrl", path(nextBody))
                })
            }
            val result = JsonArray(listOf(item)).toString()
            require(result.length <= SourceWorkshop.MAX_RULE_CHARS)
            val inspected = LegadoSourcePreflight.inspect(result).single()
            require(inspected.supportedSubset && !inspected.enabled)
            return result
        }
    }

    data class Preview(val books: Int, val chapters: Int, val text: String,
        val nextDirectories: Int, val nextContents: Int)

    fun preview(form: Form, query: String, search: String, details: String,
                directory: String, content: String): Preview {
        require(query.isNotBlank() && query.length <= 256)
        for (sample in listOf(search, directory, content) + listOf(details).filter { it.isNotBlank() }) {
            // Bounded JSON parsing; no sample values are exported.
            WorkshopJsonAnalyzer.analyze(sample)
        }
        val source = LegadoSourcePreflight.inspect(form.generate()).single()
        val reader = LegadoCssReader(source.copy(enabled = true))
        val books = reader.searchResults(search, reader.searchUrl(query), maxResults = 50)
        val book = books.firstOrNull() ?: error("No work parsed")
        val separate = form.detailToc.isNotBlank()
        require(!separate || details.isNotBlank()) { "Separate detail sample required" }
        require(separate || details.isBlank() || details == directory) { "Combined detail and directory sample expected" }
        val detail = reader.details(book, if (details.isBlank()) directory else details, book.url)
        val chapters = reader.chapters(directory, detail.tocUrl, detail.book.variables)
        val chapter = chapters.firstOrNull() ?: error("No chapter parsed")
        val html = reader.chapterHtml(content, chapter.url, chapter.variables)
        val text = Jsoup.parseBodyFragment(html).text()
        require(text.isNotBlank())
        return Preview(books.size, chapters.size, text.take(300),
            reader.nextDirectoryUrls(directory, detail.tocUrl, detail.book.variables).size,
            reader.nextContentUrls(content, chapter.url, chapter.variables).size)
    }
}
