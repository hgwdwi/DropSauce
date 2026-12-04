package org.koitharu.kotatsu.comic.source.adapter.zaimanhua

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.koitharu.kotatsu.comic.source.ComicChapter
import org.koitharu.kotatsu.comic.source.ComicPage
import org.koitharu.kotatsu.comic.source.ComicSourceAdapter
import org.koitharu.kotatsu.comic.source.ComicSourceCapability
import org.koitharu.kotatsu.comic.source.ComicSourceDescriptor
import org.koitharu.kotatsu.comic.source.ComicSourceKind
import org.koitharu.kotatsu.comic.source.ComicSourceTrust
import org.koitharu.kotatsu.comic.source.ComicWork

internal const val ZAI_MANGA_V4_SOURCE_ID = "native:zaimanhua-v4"

/**
 * Native adapter for the independently versioned V4 API.
 *
 * Image hosts are deliberately injected from verified, sanitized live responses/configuration.
 * An empty allowlist fails closed; do not populate it with guessed CDN domains.
 */
internal class ZaiMangaV4Adapter(
    private val service: ZaiMangaV4Service,
    enabled: Boolean,
    private val allowed: () -> Boolean,
    private val allowedImageHosts: Set<String> = emptySet(),
) : ComicSourceAdapter {

    override val descriptor = ComicSourceDescriptor(
        id = ZAI_MANGA_V4_SOURCE_ID,
        name = "再漫画 V4",
        kind = ComicSourceKind.KOTATSU_PARSER,
        enabled = enabled,
        trust = ComicSourceTrust.UNVERIFIED,
        capabilities = setOf(
            ComicSourceCapability.SEARCH,
            ComicSourceCapability.CHAPTERS,
            ComicSourceCapability.PAGES,
            ComicSourceCapability.AUTHENTICATION,
        ),
        language = "zh",
        homepage = "https://www.zaimanhua.com/",
    )

    override suspend fun search(query: String): List<ComicWork> {
        ensureAvailable()
        require(query.isNotBlank() && query.length <= 128 && query.none(Char::isISOControl))
        return service.search(query, 1, allowedImageHosts).map { item ->
            ComicWork(
                sourceId = descriptor.id,
                title = item.title,
                url = ZaiMangaV4Contract.detailUrl(item.id).toString(),
            )
        }
    }

    override suspend fun chapters(work: ComicWork): List<ComicChapter> {
        ensureAvailable()
        val comicId = parseWorkId(work)
        val result = service.work(comicId, allowedImageHosts)
        return result.chapters.map { chapter ->
            ComicChapter(
                sourceId = descriptor.id,
                workUrl = work.url,
                title = chapter.title,
                url = ZaiMangaV4Contract.chapterUrl(comicId, chapter.id).toString(),
                ordinal = chapter.ordinal,
            )
        }
    }

    override suspend fun pages(chapter: ComicChapter): List<ComicPage> {
        ensureAvailable()
        require(chapter.sourceId == descriptor.id)
        val comicId = parseWorkId(ComicWork(descriptor.id, "chapter", chapter.workUrl))
        val chapterId = parseChapterId(chapter.url, comicId)
        val urls = service.pages(comicId, chapterId, allowedImageHosts)
        return urls.mapIndexed { index, url ->
            ComicPage(
                sourceId = descriptor.id,
                chapterUrl = chapter.url,
                url = url,
                index = index,
            )
        }
    }

    private fun parseWorkId(work: ComicWork): String {
        require(work.sourceId == descriptor.id)
        val url = work.url.toHttpUrl()
        require(url.isHttps && url.host == ZaiMangaV4Contract.apiBase.host &&
            url.encodedPath.startsWith("/app/v1/comic/detail/") &&
            url.querySize == 0 && url.fragment == null)
        val id = url.pathSegments.last()
        require(ZaiMangaV4Contract.detailUrl(id) == url)
        return id
    }

    private fun parseChapterId(urlText: String, comicId: String): String {
        val url = urlText.toHttpUrl()
        require(url.isHttps && url.host == ZaiMangaV4Contract.apiBase.host &&
            url.encodedPath.startsWith("/app/v1/comic/chapter/") &&
            url.querySize == 0 && url.fragment == null)
        val segments = url.pathSegments
        require(segments.size >= 5 && segments[segments.size - 2] == comicId)
        val chapterId = segments.last()
        require(ZaiMangaV4Contract.chapterUrl(comicId, chapterId) == url)
        return chapterId
    }

    private fun ensureAvailable() {
        check(descriptor.enabled && allowed()) { "再漫画 V4 来源当前不可用" }
    }
}
