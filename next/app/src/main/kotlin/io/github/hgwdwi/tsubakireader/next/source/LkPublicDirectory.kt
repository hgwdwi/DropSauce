package io.github.hgwdwi.tsubakireader.next.source

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.nodes.Element
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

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

    /** Decode only the observed flat catalogue metadata. Never evaluate JavaScript or decode prose. */
    private fun nuxtChapters(root: Element, base: HttpUrl, bookId: String, expected: Int): List<NovelChapter>? {
        val scripts = root.select("script#__NUXT_DATA__")
        if (scripts.isEmpty()) return null
        if (scripts.size != 1) fail("LK 目录数据不唯一")
        val raw = scripts.single().data()
        if (raw.length > 4 * 1024 * 1024) fail("LK 目录数据超过限制")
        val table = runCatching { Json.parseToJsonElement(raw) as? JsonArray }.getOrNull()
            ?: fail("LK 目录不是 JSON 引用表")
        if (table.size > 200_000) fail("LK 目录引用表超过限制")
        fun resolve(ref: kotlinx.serialization.json.JsonElement?): kotlinx.serialization.json.JsonElement? {
            val p = ref as? JsonPrimitive ?: return ref
            // Nuxt tables may store strings and booleans directly; integer values are table references.
            if (p.isString || p.booleanOrNull != null) return p
            val index = p.intOrNull
            return index?.takeIf { it in table.indices }?.let { table[it] } ?: p
        }
        fun str(row: JsonObject, key: String): String? =
            (resolve(row[key]) as? JsonPrimitive)?.takeIf { it.isString }?.content
        fun number(row: JsonObject, key: String): Int? =
            (resolve(row[key]) as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
        fun bool(row: JsonObject, key: String): Boolean? =
            (resolve(row[key]) as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull
        fun id(row: JsonObject): String? {
            val resolved = resolve(row["id"]) as? JsonPrimitive
            val pattern = Regex("[1-9][0-9]{0,18}")
            resolved?.content?.takeIf(pattern::matches)?.let { return it }
            // A raw string is unambiguous; a raw integer may be a Nuxt table reference.
            return (row["id"] as? JsonPrimitive)?.takeIf { it.isString }
                ?.content?.takeIf(pattern::matches)
        }
        val candidateRows = table.filterIsInstance<JsonObject>().filter {
            it.containsKey("chapters") && it.containsKey("chapterCount")
        }
        // The public route ID and Nuxt's internal entity ID are different namespaces.
        // Select the unique catalogue node for this page by its declared chapter count,
        // using the visible H1 as an additional discriminator whenever it matches.
        val countMatches = candidateRows.filter { number(it, "chapterCount") == expected }
        val pageTitle = root.select("h1").map { it.text().trim() }
            .filter(String::isNotBlank).distinct().singleOrNull()
        val titleMatches = pageTitle?.let { title ->
            countMatches.filter { str(it, "title")?.trim() == title }
        }.orEmpty()
        val parents = when {
            titleMatches.size == 1 -> titleMatches
            countMatches.size == 1 -> countMatches
            else -> emptyList()
        }
        if (parents.size != 1) {
            val summary = candidateRows.take(6).joinToString(";") { row ->
                val rawId = row["id"]?.toString()?.take(32) ?: "null"
                val resolvedId = resolve(row["id"])?.toString()?.take(32) ?: "null"
                val title = str(row, "title")?.take(80) ?: "null"
                val count = number(row, "chapterCount")?.toString() ?: "null"
                "id=" + rawId + "->" + resolvedId + ",title=" + title + ",count=" + count
            }
            fail("LK 未找到唯一匹配作品的目录数据(book=" + bookId + ",expected=" + expected +
                ",table=" + table.size + ",candidates=" + candidateRows.size +
                ",countMatches=" + countMatches.size + ",titleMatches=" + titleMatches.size +
                ",h1=" + (pageTitle ?: "null") + ",rows=" + summary + ")")
        }
        val parent = parents.single()
        if (bool(parent, "chaptersLoaded") != true || bool(parent, "chaptersLoadError") != false ||
            number(parent, "chapterCount") != expected) fail("LK 目录未完成加载或数量不一致")
        val items = resolve(parent["chapters"]) as? JsonArray ?: fail("LK 章节列表无效")
        if (items.size != expected) fail("LK 完整目录数量不一致")
        val ids = mutableSetOf<String>()
        val orders = mutableSetOf<Int>()
        val chapters = items.map { item ->
            val row = resolve(item) as? JsonObject ?: fail("LK 章节引用无效")
            val cid = id(row) ?: fail("LK 章节 ID 无效")
            val title = str(row, "title")?.trim()?.takeIf { it.isNotBlank() && it.length <= 500 }
                ?: fail("LK 章节标题无效")
            val order = number(row, "order")?.takeIf { it >= 0 } ?: fail("LK 章节顺序无效")
            if (!ids.add(cid) || !orders.add(order)) fail("LK 目录 ID 或顺序重复")
            // Unknown or inconsistent permission fields always stay locked.
            val public = str(row, "accessType") == "public" &&
                bool(row, "locked") == false && bool(row, "unlocked") == true &&
                bool(row, "braveRequired") == false && bool(row, "coinChapter") == false &&
                number(row, "coinPrice") == 0 && number(row, "coinListPrice") == 0
            val url = base.newBuilder().encodedPath("/reader/$bookId/$cid").build().toString()
            NovelChapter(title, url, order, locked = !public)
        }.sortedBy { it.order }
        return chapters.mapIndexed { index, chapter -> chapter.copy(order = index) }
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
        nuxtChapters(root, base, bookId, expected)?.let { return it }
        // A bare DOM has no reliable per-chapter permission metadata. Keep all
        // entries locked unless the public metadata explicitly confirms access.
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
            if (previous == null) entries[cid] = NovelChapter(title, canonical, entries.size, locked = true)
            if (entries.size > MAX_CHAPTERS) fail("LK 目录超过安全上限")
        }
        if (entries.size != expected)
            fail("公开目录仅提取到 " + entries.size + "/" + expected + " 章，需进一步验证目录加载")
        return entries.values.toList()
    }
}
