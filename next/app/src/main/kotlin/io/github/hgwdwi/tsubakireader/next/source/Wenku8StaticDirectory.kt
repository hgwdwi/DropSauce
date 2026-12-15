package io.github.hgwdwi.tsubakireader.next.source

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.nodes.Element

/** Static public HTML detail/directory adapter. Does not implement login or content relay. */
internal object Wenku8StaticDirectory {
    private val hosts = setOf("wenku8.cc", "www.wenku8.cc", "wenku8.net", "www.wenku8.net")
    private val MAX_CHAPTERS = 20_000

    fun applies(baseUrl: String): Boolean {
        val base = baseUrl.toHttpUrlOrNull() ?: return false
        return base.isHttps && base.host in hosts && base.port == 443 &&
            base.username.isEmpty() && base.password.isEmpty()
    }

    private fun originMatches(base: HttpUrl, target: HttpUrl): Boolean =
        target.isHttps && target.host == base.host && target.port == base.port &&
            target.username.isEmpty() && target.password.isEmpty()

    fun directoryUrl(root: Element, pageUrl: String, baseUrl: String): String? {
        val base = baseUrl.toHttpUrlOrNull() ?: return null
        val page = pageUrl.toHttpUrlOrNull() ?: return null
        if (!applies(baseUrl) || !originMatches(base, page)) return null
        val links = root.select("a[href]").filter { it.text().trim() in setOf("小说目录", "小說目錄") }
            .mapNotNull { page.resolve(it.attr("href")) }
            .filter { originMatches(base, it) && it.fragment == null }
            .map { it.toString() }.distinct()
        return links.singleOrNull()
    }

    /**
     * Upstream TOC uses .css td; cells without links are volume headings.
     * Keep DOM order and chapter URL identity, never synthesize links for headings.
     */
    fun chapters(root: Element, pageUrl: String, baseUrl: String): List<NovelChapter> {
        val base = baseUrl.toHttpUrlOrNull() ?: return emptyList()
        val page = pageUrl.toHttpUrlOrNull() ?: return emptyList()
        if (!applies(baseUrl) || !originMatches(base, page)) return emptyList()
        val rows = root.select(".css td")
        val found = linkedMapOf<String, NovelChapter>()
        for (cell in rows) {
            val links = cell.select("a[href]").filter { it.text().isNotBlank() }
            if (links.size != 1) continue
            val link = links.single()
            val href = link.attr("href").trim()
            if (href.isBlank() || href.startsWith("#")) continue
            val target = page.resolve(href) ?: continue
            if (!originMatches(base, target) || target.fragment != null || target == page) continue
            val url = target.toString()
            if (url !in found) {
                if (found.size >= MAX_CHAPTERS) throw LegadoSourceException("TOC_PARSE", "文库章节目录超过安全上限")
                found[url] = NovelChapter(link.text().trim(), url, found.size)
            }
        }
        return found.values.toList()
    }
}
