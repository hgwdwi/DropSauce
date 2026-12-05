package org.koitharu.kotatsu.comic.source.adapter.dumanwu

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.HttpUrl
import org.koitharu.kotatsu.comic.source.ComicChapter
import org.koitharu.kotatsu.comic.source.ComicPage
import org.koitharu.kotatsu.comic.source.ComicPageContent
import org.koitharu.kotatsu.comic.source.ComicPageContentProvider
import org.koitharu.kotatsu.comic.source.ComicSourceAdapter
import org.koitharu.kotatsu.comic.source.ComicSourceCapability
import org.koitharu.kotatsu.comic.source.ComicSourceDescriptor
import org.koitharu.kotatsu.comic.source.ComicSourceKind
import org.koitharu.kotatsu.comic.source.ComicSourceTrust
import org.koitharu.kotatsu.comic.source.ComicWork
import org.koitharu.kotatsu.legado.LegadoUrl
import org.koitharu.kotatsu.legado.LegadoRequestPacingRegistry

internal const val DUMANWU_SOURCE_ID = "legado:dumanwu"

/** Native adapter for the imported 读漫屋 rule; JavaScript and WebView execution are not used. */
internal class DumanwuAdapter(
    private val base: HttpUrl,
    enabled: Boolean,
    private val ensureSourceEnabled: suspend () -> Unit,
    private val allowed: () -> Boolean,
    private val transport: DumanwuTransport = DumanwuOnline(base),
) : ComicSourceAdapter, ComicPageContentProvider {

    private val knownPages = LinkedHashSet<ComicPage>()

    init {
        // The imported rule declares 6 requests per 1200 ms; use a conservative 200 ms gate.
        LegadoRequestPacingRegistry.register(base, 200L)
    }

    override val descriptor = ComicSourceDescriptor(
        id = DUMANWU_SOURCE_ID,
        name = "读漫屋",
        kind = ComicSourceKind.LEGADO_RULE,
        enabled = enabled,
        trust = ComicSourceTrust.UNVERIFIED,
        capabilities = setOf(
            ComicSourceCapability.SEARCH,
            ComicSourceCapability.CHAPTERS,
            ComicSourceCapability.PAGES,
        ),
        language = "zh",
        homepage = base.toString(),
    )

    private suspend fun ensureAvailable() {
        currentCoroutineContext().ensureActive()
        check(descriptor.enabled && allowed()) { "读漫屋来源当前不可用" }
        ensureSourceEnabled()
        currentCoroutineContext().ensureActive()
        check(allowed()) { "漫画来源权限已变化" }
    }

    override suspend fun search(query: String): List<ComicWork> {
        require(query.isNotBlank() && query.length <= 256 && query.none { it.isISOControl() })
        ensureAvailable()
        val url = DumanwuSource.searchUrl(base)
        val html = transport.htmlPostForm(url, mapOf("k" to query))
        ensureAvailable()
        return DumanwuSource.searchItems(html, url, base).map {
            ComicWork(DUMANWU_SOURCE_ID, it.title, it.url)
        }
    }

    override suspend fun chapters(work: ComicWork): List<ComicChapter> {
        require(work.sourceId == DUMANWU_SOURCE_ID)
        val detailUrl = LegadoUrl.parse(work.url)
        DumanwuSource.requireSiteOrigin(detailUrl, base)
        ensureAvailable()
        val html = transport.htmlGet(detailUrl)
        ensureAvailable()
        val directory = DumanwuSource.chapterDirectory(html, detailUrl, base)
        val combined = ArrayList<Pair<String, String>>(directory.chapters.size)
        combined += directory.chapters
        if (directory.hasMore) {
            ensureAvailable()
            val moreRaw = transport.jsonPostForm(
                DumanwuSource.moreChaptersUrl(base),
                mapOf("id" to directory.workId),
                referer = detailUrl,
            )
            ensureAvailable()
            combined += DumanwuSource.moreChapters(moreRaw, directory.workId, base)
        }
        val chapters = combined.distinctBy { it.second }
        require(chapters.isNotEmpty()) { "读漫屋没有返回章节" }
        require(chapters.size <= MAX_CHAPTERS)
        return chapters.mapIndexed { index, (title, url) ->
            ComicChapter(
                sourceId = DUMANWU_SOURCE_ID,
                workUrl = work.url,
                title = title,
                url = url,
                ordinal = index,
            )
        }
    }

    override suspend fun pages(chapter: ComicChapter): List<ComicPage> {
        require(chapter.sourceId == DUMANWU_SOURCE_ID)
        val url = LegadoUrl.parse(chapter.url)
        DumanwuSource.requireSiteOrigin(url, base)
        ensureAvailable()
        val html = transport.htmlGet(url)
        ensureAvailable()
        val pageUrls = DumanwuSource.pageUrls(html, url, base)
        val pages = pageUrls.mapIndexed { index, pageUrl ->
            ComicPage(DUMANWU_SOURCE_ID, chapter.url, pageUrl, index)
        }
        require(pages.size <= MAX_PAGE_REFERENCES) {
            "读漫屋单章图片数量超过安全上限"
        }
        synchronized(knownPages) {
            knownPages.addAll(pages)
            while (knownPages.size > MAX_PAGE_REFERENCES) {
                val iterator = knownPages.iterator()
                iterator.next()
                iterator.remove()
            }
        }
        return pages
    }

    override suspend fun loadPageContent(page: ComicPage): ComicPageContent {
        require(page.sourceId == DUMANWU_SOURCE_ID)
        require(synchronized(knownPages) { page in knownPages }) {
            "漫画图片不属于当前读漫屋来源会话"
        }
        val url = LegadoUrl.parse(page.url)
        require(url.isHttps && url.username.isEmpty() && url.password.isEmpty() && url.fragment == null)
        require(LegadoRedirectPolicyForDumanwu.isAllowed(url, base))
        ensureAvailable()
        val referer = LegadoUrl.parse(page.chapterUrl)
        DumanwuSource.requireSiteOrigin(referer, base)
        val response = transport.image(url, referer)
        try {
            require(response.request.url == url)
            ensureAvailable()
            return ComicPageContent(url = page.url, response = response)
        } catch (error: Throwable) {
            runCatching { response.close() }
            throw error
        }
    }

    private companion object {
        const val MAX_CHAPTERS = 10000
        const val MAX_PAGE_REFERENCES = 512
    }
}

/** Keep the page-reference check identical to the parser's explicit host allowlist. */
private object LegadoRedirectPolicyForDumanwu {
    fun isAllowed(url: HttpUrl, base: HttpUrl): Boolean =
        org.koitharu.kotatsu.legado.LegadoRedirectPolicy.isSameOrigin(base, url) ||
            DumanwuSource.isAllowedHost(url.host)
}
