package io.github.hgwdwi.tsubakireader.next.source

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.nodes.Element

/** Current public LK routes, separate from the legacy Nuxt /cn/series and /cn/detail routes. */
internal object LkPublicDirectory {
    private val bookPath = Regex("""^/book/([1-9][0-9]{0,18})/?$""")
    private val readerPath = Regex("""^/reader/([1-9][0-9]{0,18})/([1-9][0-9]{0,18})/?$""")
    private val declaredCount = Regex("""(?:^|\s)([0-9]{1,6})\s*章\s*[·・]\s*最近更新""")
    private const val MAX_CHAPTERS = 20_000

    private fun fail(message: String): Nothing = throw LegadoSourceException("LK_PUBLIC_TOC", message)
    private fun publicUrl(value: String): HttpUrl? = value.toHttpUrlOrNull()?.takeIf {
        LkNovelJsonDecoder.applies(value) && it.query == null && it.fragment == null
    }
    fun isBookUrl(value: String): Boolean =
        publicUrl(value)?.encodedPath?.let(bookPath::matches) == true
    fun isReaderUrl(value: String): Boolean =
        publicUrl(value)?.encodedPath?.let(readerPath::matches) == true

    fun searchUrl(base: String, keyword: String, page: Int): String {
        require(LkNovelJsonDecoder.applies(base) && keyword.isNotBlank() && page >= 1)
        return base.toHttpUrlOrNull()!!.newBuilder().encodedPath("/search")
            .query(null).fragment(null)
            .addQueryParameter("keyword", keyword).addQueryParameter("query", keyword)
            .addQueryParameter("title", keyword).addQueryParameter("page", page.toString())
            .addQueryParameter("sort", "relevance").build().toString()
    }

    fun searchHits(root: Element, sourceId: String, searchUrl: String): List<NovelSearchHit> {
        val base = searchUrl.toHttpUrlOrNull()?.takeIf { LkNovelJsonDecoder.applies(searchUrl) }
            ?: fail("LK 搜索地址无效")
        val results = root.select(".search-results").singleOrNull()
            ?: fail("未找到唯一公开搜索结果容器")
        val rows = results.select(".search-book-row")
        if (rows.size > 1000) fail("LK 搜索结果超过限制")
        val hits = linkedMapOf<String, NovelSearchHit>()
        for (row in rows) {
            val link = row.select("a.search-book-link[href]").singleOrNull()
                ?: fail("搜索条目缺少唯一作品链接")
            val target = base.resolve(link.attr("href")) ?: fail("搜索作品地址无效")
            if (target.host != base.host || !isBookUrl(target.toString())) fail("搜索作品链接超出公开路由")
            val title = link.selectFirst(".search-hit")?.text()?.trim()
                ?.takeIf(String::isNotBlank) ?: link.text().trim().takeIf(String::isNotBlank)
                ?: fail("搜索作品标题为空")
            val cover = row.selectFirst("img.pc-book-cover-img")?.let {
                base.resolve(it.attr("src"))?.takeIf { url -> url.isHttps && url.username.isEmpty() && url.password.isEmpty() }?.toString()
            }
            val canonical = target.newBuilder().encodedPath(target.encodedPath.trimEnd('/')).build().toString()
            hits.putIfAbsent(canonical, NovelSearchHit(sourceId, title, null, canonical, cover, null))
        }
        // Empty results require explicit empty-state evidence; don't claim no hits from broken HTML.
        if (hits.isEmpty()) fail("公开搜索无可验证作品结果")
        return hits.values.toList()
    }

    fun detail(root: Element, sourceId: String, bookUrl: String): NovelDetail {
        if (!isBookUrl(bookUrl)) fail("LK 新版作品链接无效")
        val title = root.select("h1").map { it.text().trim() }.filter(String::isNotBlank).distinct()
            .singleOrNull() ?: fail("未找到唯一的公开作品标题")
        return NovelDetail(sourceId, title, null, null, null, bookUrl)
    }

    /** Validate the visible chapter count before treating a public DOM as a complete TOC. */
    fun chapters(root: Element, bookUrl: String): List<NovelChapter> {
        val base = publicUrl(bookUrl) ?: fail("LK 新版作品链接无效")
        val bookId = bookPath.matchEntire(base.encodedPath)?.groupValues?.get(1)
            ?: fail("LK 作品 ID 无效")
        val counts = declaredCount.findAll(root.text()).mapNotNull { it.groupValues[1].toIntOrNull() }
            .distinct().toList()
        val expected = counts.singleOrNull()?.takeIf { it in 1..MAX_CHAPTERS }
            ?: fail("无法确认完整目录章节数量")
        val entries = linkedMapOf<String, NovelChapter>()
        for (anchor in root.select("a[href]")) {
            val target = base.resolve(anchor.attr("href")) ?: continue
            if (target.host != base.host || target.scheme != base.scheme || target.port != base.port ||
                !isReaderUrl(target.toString())) continue
            val match = readerPath.matchEntire(target.encodedPath) ?: continue
            if (match.groupValues[1] != bookId) continue
            val title = anchor.text().trim()
            if (title.isBlank()) continue
            val cid = match.groupValues[2]
            val canonical = base.newBuilder().encodedPath("/reader/$bookId/$cid").build().toString()
            val previous = entries[cid]
            if (previous != null && previous.title != title) fail("同章节 ID 的标题不一致")
            if (previous == null) entries[cid] = NovelChapter(title, canonical, entries.size)
            if (entries.size > MAX_CHAPTERS) fail("LK 目录超过安全上限")
        }
        if (entries.size != expected)
            fail("公开目录仅提取到 " + entries.size + "/" + expected + " 章，需进一步验证目录加载")
        return entries.values.toList()
    }
}
