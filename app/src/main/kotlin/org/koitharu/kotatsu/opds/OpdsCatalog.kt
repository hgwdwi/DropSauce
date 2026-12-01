package org.koitharu.kotatsu.opds

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.concurrent.TimeUnit

internal data class OpdsLink(val url: String, val title: String, val type: String, val rel: String = "")
internal data class OpdsEntry(val title: String, val author: String, val navigation: OpdsLink?, val acquisitions: List<OpdsLink>)
internal data class OpdsPage(val title: String, val entries: List<OpdsEntry>, val next: OpdsLink?)

internal object OpdsCatalog {
    private const val MAX_BYTES = 2 * 1024 * 1024
    private const val MAX_ENTRIES = 500
    private const val ACQUISITION = "http://opds-spec.org/acquisition"
    private val client = OkHttpClient.Builder()
        .followRedirects(false).followSslRedirects(false)
        .connectTimeout(10, TimeUnit.SECONDS).callTimeout(25, TimeUnit.SECONDS)
        .build()

    fun secureUrl(raw: String): HttpUrl {
        val url = raw.trim().toHttpUrlOrNull() ?: error("Invalid OPDS URL")
        require(url.isHttps && url.username.isEmpty() && url.password.isEmpty()) { "HTTPS URL without embedded credentials required" }
        return url
    }

    fun fetch(raw: String, session: OpdsSession? = null): OpdsPage {
        val url = secureUrl(raw)
        val builder = Request.Builder().url(url)
            .header("Accept", "application/opds+json, application/atom+xml;q=0.9, application/xml;q=0.8, text/xml;q=0.7")
        val request = (session?.authorize(builder, url) ?: builder).build()
        return client.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "OPDS HTTP ${response.code}" }
            val body = response.body
            require(body.contentLength() <= MAX_BYTES) { "OPDS response too large" }
            parseCatalog(readBounded(body.byteStream()), url.toString())
        }
    }

    internal fun readBounded(input: InputStream): String {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            require(output.size() <= MAX_BYTES - n) { "OPDS response too large" }
            output.write(buffer, 0, n)
        }
        return output.toString(Charsets.UTF_8.name())
    }

    fun parseCatalog(raw: String, pageUrl: String): OpdsPage {
        val content = raw.removePrefix("\uFEFF").trimStart()
        return when (content.firstOrNull()) {
            '{' -> Opds2Catalog.parse(content, pageUrl)
            '<' -> parse(content, pageUrl)
            else -> error("Unsupported OPDS response")
        }
    }

    fun parse(xml: String, pageUrl: String): OpdsPage {
        require(xml.length <= MAX_BYTES)
        require(!xml.contains("<!DOCTYPE", ignoreCase = true) && !xml.contains("<!ENTITY", ignoreCase = true)) { "DTD not supported" }
        val base = secureUrl(pageUrl)
        val document = Jsoup.parse(xml, base.toString(), Parser.xmlParser())
        val feed = document.children().singleOrNull { it.tagName() == "feed" }
            ?: error("Expected an OPDS 1.x Atom feed")
        require(feed.attr("xmlns") == "http://www.w3.org/2005/Atom") { "Expected Atom namespace" }
        require(document.getAllElements().none { it.hasAttr("xml:base") }) { "XML base overrides not supported" }

        fun children(element: Element, name: String) = element.children().filter { it.tagName() == name }
        fun label(element: Element, name: String) = children(element, name).firstOrNull()?.text().orEmpty().take(400)
        fun link(element: Element, sameOrigin: Boolean): OpdsLink? {
            val href = element.attr("href").takeIf(String::isNotBlank) ?: return null
            val url = base.resolve(href) ?: return null
            if (!url.isHttps || url.username.isNotEmpty() || url.password.isNotEmpty()) return null
            if (sameOrigin && (url.host != base.host || url.port != base.port)) return null
            return OpdsLink(url.toString(), element.attr("title").take(100), element.attr("type").take(160), element.attr("rel").take(160))
        }
        fun isFeed(element: Element): Boolean =
            element.attr("type").substringBefore(';').trim().equals("application/atom+xml", ignoreCase = true)

        val entries = children(feed, "entry")
        require(entries.size <= MAX_ENTRIES) { "Too many OPDS entries; use a paginated feed" }
        val books = entries.mapNotNull { entry ->
            val title = label(entry, "title").takeIf(String::isNotBlank) ?: return@mapNotNull null
            val links = children(entry, "link")
            val navigation = links.firstOrNull { isFeed(it) && it.attr("rel") in setOf("", "subsection", "alternate") }?.let { link(it, true) }
            val acquisitions = links.filter {
                val rel = it.attr("rel")
                rel == ACQUISITION || rel.startsWith("$ACQUISITION/")
            }.mapNotNull { link(it, false) }.distinctBy { it.url }.take(12)
            val author = children(entry, "author").firstOrNull()?.let { label(it, "name") }.orEmpty()
            OpdsEntry(title, author, navigation, acquisitions)
        }
        val next = children(feed, "link").firstOrNull { it.attr("rel") == "next" }?.let { link(it, true) }
        return OpdsPage(label(feed, "title"), books, next)
    }
}
