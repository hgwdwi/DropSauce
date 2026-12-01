package org.koitharu.kotatsu.opds

import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.util.concurrent.TimeUnit

/** WebDAV browsing uses the shared book-list model but a separate, read-only protocol adapter. */
internal object WebDavCatalog {
    private const val MAX_BYTES = 2 * 1024 * 1024
    private const val MAX_ENTRIES = 500
    private val client = OkHttpClient.Builder()
        .followRedirects(false).followSslRedirects(false)
        .connectTimeout(10, TimeUnit.SECONDS).callTimeout(25, TimeUnit.SECONDS).build()

    fun directory(raw: String): HttpUrl {
        val url = OpdsCatalog.secureUrl(raw)
        require(url.query == null && url.fragment == null && safeSegments(url)) { "Invalid WebDAV directory" }
        return if (url.encodedPath.endsWith('/')) url else url.newBuilder().addPathSegment("").build()
    }

    private fun safeSegments(url: HttpUrl): Boolean = url.pathSegments.all { segment ->
        segment != "." && segment != ".." && segment.none {
            it == '/' || it == '\\' || it == '%' || it.isISOControl()
        }
    }

    private fun member(base: HttpUrl, href: String): HttpUrl? {
        val url = base.resolve(href) ?: return null
        if (!url.isHttps || url.host != base.host || url.port != base.port ||
            url.username.isNotEmpty() || url.password.isNotEmpty() ||
            url.query != null || url.fragment != null || !safeSegments(url)) return null
        val parent = base.pathSegments.dropLastWhile { it.isEmpty() }
        val path = url.pathSegments.dropLastWhile { it.isEmpty() }
        if (path.size != parent.size + 1 || path.take(parent.size) != parent || path.last().isBlank()) return null
        return url
    }

    fun fetch(raw: String, session: OpdsSession? = null): OpdsPage {
        val url = directory(raw)
        val body = """<D:propfind xmlns:D="DAV:"><D:prop><D:resourcetype/><D:getcontentlength/></D:prop></D:propfind>"""
            .toRequestBody("application/xml; charset=utf-8".toMediaType())
        val builder = Request.Builder().url(url).header("Depth", "1").method("PROPFIND", body)
        val request = (session?.authorize(builder, url) ?: builder).build()
        return client.newCall(request).execute().use { response ->
            check(response.code == 207) { "WebDAV HTTP ${response.code}" }
            require(response.body.contentLength() <= MAX_BYTES)
            parse(OpdsCatalog.readBounded(response.body.byteStream()), url.toString())
        }
    }

    private fun Element.dav(local: String): Boolean {
        val tag = tagName()
        if (tag.substringAfter(':') != local) return false
        val prefix = tag.substringBefore(':', "")
        val attr = if (prefix.isEmpty()) "xmlns" else "xmlns:$prefix"
        var node: Element? = this
        while (node != null) {
            if (node.hasAttr(attr)) return node.attr(attr) == "DAV:"
            node = node.parent()
        }
        return false
    }

    private fun Element.davChildren(local: String) = children().filter { it.dav(local) }
    private fun Element.success(): Boolean =
        davChildren("status").singleOrNull()?.text()?.trim()?.split(Regex("\\s+"))
            ?.getOrNull(1)?.toIntOrNull()?.let { it in 200..299 } == true

    fun parse(xml: String, raw: String): OpdsPage {
        require(xml.length <= MAX_BYTES)
        require(!xml.contains("<!DOCTYPE", ignoreCase = true) && !xml.contains("<!ENTITY", ignoreCase = true))
        val base = directory(raw)
        val document = Jsoup.parse(xml, base.toString(), Parser.xmlParser())
        require(document.getAllElements().none { it.hasAttr("xml:base") })
        val root = document.children().singleOrNull { it.dav("multistatus") }
            ?: error("Expected DAV multistatus")
        val responses = root.davChildren("response")
        require(responses.size <= MAX_ENTRIES + 1) { "WebDAV directory exceeds entry limit" }
        val entries = responses.mapNotNull { response ->
            val href = response.davChildren("href").singleOrNull()?.text()?.trim() ?: return@mapNotNull null
            val url = member(base, href) ?: return@mapNotNull null
            val properties = response.davChildren("propstat").filter { it.success() }
                .flatMap { it.davChildren("prop") }
            val resourceType = properties.flatMap { it.davChildren("resourcetype") }.singleOrNull()
                ?: return@mapNotNull null
            val title = url.pathSegments.dropLastWhile { it.isEmpty() }.last().take(400)
            if (resourceType.davChildren("collection").isNotEmpty()) {
                OpdsEntry(title, "", OpdsLink(directory(url.toString()).toString(), title, "application/xml"), emptyList())
            } else {
                if (resourceType.children().isNotEmpty()) return@mapNotNull null
                val type = when (title.substringAfterLast('.', "").lowercase()) {
                    "epub" -> "application/epub+zip"
                    "cbz" -> "application/vnd.comicbook+zip"
                    "pdf" -> "application/pdf"
                    else -> return@mapNotNull null
                }
                if (url.encodedPath.endsWith('/')) return@mapNotNull null
                val size = properties.flatMap { it.davChildren("getcontentlength") }
                    .firstOrNull()?.text()?.toLongOrNull()
                if (size != null && (size <= 0 || size > OpdsDownload.MAX_BYTES)) return@mapNotNull null
                OpdsEntry(title.substringBeforeLast('.'), "", null, listOf(
                    OpdsLink(url.toString(), title, type, "http://opds-spec.org/acquisition")
                ))
            }
        }.distinctBy { it.navigation?.url ?: it.acquisitions.first().url }
            .sortedWith(compareBy<OpdsEntry> { it.navigation == null }.thenBy { it.title.lowercase() })
        return OpdsPage(base.pathSegments.dropLastWhile { it.isEmpty() }.lastOrNull() ?: base.host, entries, null)
    }
}
