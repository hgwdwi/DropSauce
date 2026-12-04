package org.koitharu.kotatsu.comic.source.adapter.zaimanhua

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
import org.koitharu.kotatsu.legado.LegadoCookieJar
import org.koitharu.kotatsu.legado.LegadoUrl
import org.koitharu.kotatsu.legado.ZaiMangaSource
import java.io.File

/** Stable identity for the built-in 再漫画 source. */
internal const val ZAI_MANGA_SOURCE_ID = "legado:zaimanhua"

/** Dedicated native adapter for the imported 再漫画 rule; it does not evaluate Legado JavaScript. */
internal class ZaiMangaAdapter(
    sourceId: String = ZAI_MANGA_SOURCE_ID,
    cookieDirectory: File,
    enabled: Boolean,
    private val ensureSourceEnabled: suspend () -> Unit,
    private val allowed: () -> Boolean,
    private val cdn: HttpUrl? = null,
    private val transport: ZaiMangaTransport = ZaiMangaOnline(
        LegadoCookieJar.forSource(cookieDirectory, ZaiMangaSource.base.toString()),
        cdn,
    ),
) : ComicSourceAdapter, ComicPageContentProvider {

    private val knownPages = LinkedHashSet<ComicPage>()

    override val descriptor = ComicSourceDescriptor(
        id = sourceId,
        name = "再漫画",
        kind = ComicSourceKind.LEGADO_RULE,
        enabled = enabled,
        trust = ComicSourceTrust.UNVERIFIED,
        capabilities = setOf(
            ComicSourceCapability.SEARCH,
            ComicSourceCapability.CHAPTERS,
            ComicSourceCapability.PAGES,
        ),
        language = "zh",
        homepage = ZaiMangaSource.base.toString(),
    )

    /** Clear only this source's isolated cookie session. */
    fun clearCookies() = transport.clearCookies()

    private suspend fun ensureAvailable() {
        currentCoroutineContext().ensureActive()
        check(descriptor.enabled && allowed()) { "再漫画来源当前不可用" }
        ensureSourceEnabled()
        currentCoroutineContext().ensureActive()
        check(allowed()) { "漫画搜索权限已变化" }
    }

    override suspend fun search(query: String): List<ComicWork> {
        require(query.isNotBlank() && query.length <= 256 && query.none { it.isISOControl() })
        ensureAvailable()
        val url = ZaiMangaSource.searchUrl(query)
        val html = transport.html(url)
        ensureAvailable()
        return ZaiMangaSource.searchItems(html, url, cdn).map {
            ComicWork(descriptor.id, it.title, it.url)
        }
    }

    override suspend fun chapters(work: ComicWork): List<ComicChapter> {
        require(work.sourceId == descriptor.id)
        ensureAvailable()
        val slug = ZaiMangaSource.slugFromDetailUrl(work.url)
        val detailUrl = ZaiMangaSource.detailUrl(slug)
        val raw = transport.json(detailUrl)
        ensureAvailable()
        val metadata = ZaiMangaSource.work(raw, detailUrl, cdn)
        val directory = ZaiMangaSource.directory(raw, detailUrl)
        var currentVolume: String? = null
        var ordinal = 0
        val chapters = directory.mapNotNull { entry ->
            when (entry) {
                is ZaiMangaSource.DirectoryItem.Volume -> {
                    currentVolume = entry.title
                    null
                }
                is ZaiMangaSource.DirectoryItem.Chapter -> {
                    val title = currentVolume?.let { "$it · ${entry.title}" } ?: entry.title
                    ComicChapter(
                        sourceId = descriptor.id,
                        workUrl = work.url,
                        title = title,
                        url = ZaiMangaSource.chapterUrl(metadata.id, entry.id).toString(),
                        ordinal = ordinal++,
                    )
                }
            }
        }
        require(chapters.isNotEmpty())
        return chapters
    }

    override suspend fun pages(chapter: ComicChapter): List<ComicPage> {
        require(chapter.sourceId == descriptor.id)
        ZaiMangaSource.slugFromDetailUrl(chapter.workUrl)
        val url = LegadoUrl.parse(chapter.url)
        require(url.isHttps && url.username.isEmpty() && url.password.isEmpty() && url.fragment == null)
        require(url.encodedPath == "/api/v1/comic1/chapter/detail")
        require(url.queryParameter("channel") == "pc")
        require(url.queryParameter("app_name") == "zmh")
        require(url.queryParameter("version") == "1.0.0")
        val comicId = singleQueryValue(url, "comic_id")
        val chapterId = singleQueryValue(url, "chapter_id")
        require(ZaiMangaSource.chapterUrl(comicId, chapterId) == url) { "Unrecognized chapter API URL" }
        ensureAvailable()
        val raw = transport.json(url)
        ensureAvailable()
        val result = ZaiMangaSource.chapterPages(raw, url, comicId, chapterId, cdn)
        val pages = result.pages.mapIndexed { index, imageUrl ->
            ComicPage(descriptor.id, chapter.url, imageUrl, index)
        }
        synchronized(knownPages) {
            if (knownPages.size + pages.size > MAX_PAGE_REFERENCES) knownPages.clear()
            knownPages.addAll(pages)
        }
        return pages
    }

    override suspend fun loadPageContent(page: ComicPage): ComicPageContent {
        require(page.sourceId == descriptor.id)
        require(synchronized(knownPages) { page in knownPages }) { "漫画图片不属于当前来源会话" }
        val url = LegadoUrl.parse(page.url)
        require(url.isHttps && url.username.isEmpty() && url.password.isEmpty() && url.fragment == null)
        require(url.host == ZaiMangaSource.base.host ||
            (cdn != null && url.scheme == cdn.scheme && url.host == cdn.host && url.port == cdn.port))
        ensureAvailable()
        val response = transport.image(url)
        try {
            require(response.request.url == url)
            ensureAvailable()
            return ComicPageContent(url = page.url, response = response)
        } catch (error: Throwable) {
            runCatching { response.close() }
            throw error
        }
    }

    private fun singleQueryValue(url: HttpUrl, key: String): String {
        val values = url.queryParameterValues(key)
        require(values.size == 1)
        return requireNotNull(values.single())
    }

    private companion object {
        const val MAX_PAGE_REFERENCES = 512
    }
}
