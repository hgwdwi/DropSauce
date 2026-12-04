package org.koitharu.kotatsu.comic.source.adapter.customcss

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.HttpUrl
import okhttp3.Response
import org.koitharu.kotatsu.comic.source.ComicAdapterSearchPage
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
import org.koitharu.kotatsu.legado.MangaWorkshopOnline
import org.koitharu.kotatsu.legado.MangaWorkshopSource
import java.util.concurrent.ConcurrentHashMap

/**
 * Adapter for the existing restricted CSS manga-rule workshop.
 *
 * Registry persistence and UI policy are injected as callbacks. The generic comic engine therefore
 * does not depend on the Legado package or on the workshop's storage implementation.
 */
internal class MangaWorkshopCssAdapter(
    private val sourceId: String,
    raw: String,
    cdnRaw: String,
    enabled: Boolean,
    private val ensureSourceEnabled: suspend () -> Unit,
    private val allowed: () -> Boolean,
    private val loadSearch: suspend (MangaWorkshopSource.Source, String, Int) -> List<MangaWorkshopSource.Item> =
        MangaWorkshopOnline::search,
    private val loadChapter: suspend (MangaWorkshopSource.Source, String, HttpUrl?) -> MangaWorkshopOnline.Chapter =
        MangaWorkshopOnline::chapter,
    private val loadImageResponse: suspend (MangaWorkshopOnline.Chapter, Int) -> Response =
        MangaWorkshopOnline::imageResponse,
    private val loadDirectory: suspend (MangaWorkshopSource.Source, String) -> List<MangaWorkshopSource.Item> =
        MangaWorkshopOnline::directory,
) : ComicSourceAdapter, ComicPageContentProvider {

    private val source = MangaWorkshopSource.parse(raw)
    private val cdn = MangaWorkshopSource.cdnOrigin(cdnRaw)
    private val pageRefs = ConcurrentHashMap<ComicPage, PageRef>()

    override val descriptor = ComicSourceDescriptor(
        id = sourceId,
        name = source.name,
        kind = ComicSourceKind.CUSTOM_CSS,
        enabled = enabled,
        trust = ComicSourceTrust.USER_CONFIGURED,
        homepage = source.base.toString(),
        capabilities = setOf(
            ComicSourceCapability.SEARCH,
            ComicSourceCapability.CHAPTERS,
            ComicSourceCapability.PAGES,
            ComicSourceCapability.PAGINATION,
        ),
    )

    override suspend fun search(query: String): List<ComicWork> {
        ensureAvailable()
        val items = loadSearch(source, query, 1)
        ensureAvailable()
        return items.map { ComicWork(sourceId, it.title, it.url) }
    }

    /**
     * Pages the validated CSS search result list in bounded batches. When the source explicitly
     * declares {{page}} in its search URL, the adapter advances to the next numeric page; otherwise
     * it only slices the current HTML result page and never guesses a next-page URL.
     */
    override suspend fun searchPage(
        query: String,
        continuationToken: String?,
    ): ComicAdapterSearchPage {
        require(query.isNotBlank() && query.length <= 256)
        ensureAvailable()
        val token = parseSearchToken(continuationToken)
        val items = loadSearch(source, query, token.pageNumber)
        ensureAvailable()
        require(items.size <= MangaWorkshopSource.MAX_PAGES) { "CSS source returned too many search results" }

        val pageItems = items.drop(token.offset).take(SEARCH_PAGE_SIZE)
        val nextOffset = token.offset + pageItems.size
        val nextToken = when {
            nextOffset < items.size -> searchToken(token.pageNumber, nextOffset)
            pageItems.isNotEmpty() &&
                MangaWorkshopSource.supportsSearchPagination(source) &&
                token.pageNumber < MangaWorkshopSource.MAX_SEARCH_PAGE_NUMBER ->
                searchToken(token.pageNumber + 1, 0)
            else -> null
        }
        return ComicAdapterSearchPage(
            works = pageItems.map { ComicWork(sourceId, it.title, it.url) },
            nextToken = nextToken,
            totalCount = null,
        )
    }

    private data class SearchToken(val pageNumber: Int, val offset: Int)

    private fun parseSearchToken(raw: String?): SearchToken {
        if (raw == null) return SearchToken(pageNumber = 1, offset = 0)
        val parts = raw.split(':')
        require(parts.size == 4 && parts[0] == "css" && parts[1] == "v1") {
            "Invalid CSS search continuation"
        }
        val pageNumber = parts[2].toIntOrNull() ?: error("Invalid CSS page number")
        val offset = parts[3].toIntOrNull() ?: error("Invalid CSS result offset")
        require(pageNumber in 1..MangaWorkshopSource.MAX_SEARCH_PAGE_NUMBER)
        require(offset in 0..MangaWorkshopSource.MAX_PAGES && offset % SEARCH_PAGE_SIZE == 0)
        require(offset == 0 || offset < MangaWorkshopSource.MAX_PAGES)
        require(MangaWorkshopSource.supportsSearchPagination(source) || pageNumber == 1) {
            "CSS source does not declare page-number pagination"
        }
        return SearchToken(pageNumber, offset)
    }

    private fun searchToken(pageNumber: Int, offset: Int): String =
        "css:v1:$pageNumber:$offset"

    override suspend fun chapters(work: ComicWork): List<ComicChapter> {
        require(work.sourceId == sourceId)
        ensureAvailable()
        val items = loadDirectory(source, work.url)
        ensureAvailable()
        return items.mapIndexed { index, item ->
            ComicChapter(sourceId, work.url, item.title, item.url, index)
        }
    }

    override suspend fun pages(chapter: ComicChapter): List<ComicPage> {
        require(chapter.sourceId == sourceId)
        ensureAvailable()
        val loaded = loadChapter(source, chapter.url, cdn)
        ensureAvailable()
        val pages = loaded.pages.mapIndexed { index, url ->
            ComicPage(sourceId, loaded.url, url, index) to PageRef(loaded, index)
        }
        if (pageRefs.size + pages.size > MAX_CACHED_PAGE_REFS) {
            pageRefs.clear()
        }
        pages.forEach { (page, ref) -> pageRefs[page] = ref }
        return pages.map { it.first }
    }

    /**
     * Uses the workshop's no-redirect client and bounded image response path. Returning a
     * source-owned response prevents the generic reader from silently following an untrusted
     * cross-origin redirect or dropping the workshop's MIME/size checks.
     */
    override suspend fun loadPageContent(page: ComicPage): ComicPageContent {
        require(page.sourceId == sourceId)
        val ref = pageRefs[page] ?: error("CSS page is no longer available in this adapter session")
        ensureAvailable()
        val response = loadImageResponse(ref.chapter, ref.index)
        try {
            require(response.request.url.toString() == page.url) {
                "CSS image transport returned a response for a different page"
            }
            currentCoroutineContext().ensureActive()
            ensureAvailable()
            return ComicPageContent(
                url = page.url,
                response = response,
            )
        } catch (e: Exception) {
            response.close()
            throw e
        }
    }

    private suspend fun ensureAvailable() {
        check(allowed()) { "Comic operation is no longer active" }
        ensureSourceEnabled()
    }

    private data class PageRef(
        val chapter: MangaWorkshopOnline.Chapter,
        val index: Int,
    )

    private companion object {
        const val MAX_CACHED_PAGE_REFS = 512
        const val SEARCH_PAGE_SIZE = 20
    }
}
