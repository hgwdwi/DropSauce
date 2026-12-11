package org.koitharu.kotatsu.comic.source.adapter.mihon

import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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
import org.koitharu.kotatsu.core.parser.MangaRepository
import org.koitharu.kotatsu.core.parser.PagedMangaRepository
import org.koitharu.kotatsu.mihon.model.MihonMangaSource
import org.koitharu.kotatsu.parsers.model.Manga
import org.koitharu.kotatsu.parsers.model.MangaChapter
import org.koitharu.kotatsu.parsers.model.MangaListFilter
import org.koitharu.kotatsu.parsers.model.MangaPage
import org.koitharu.kotatsu.parsers.model.SortOrder
import java.util.concurrent.ConcurrentHashMap

/**
 * Bridges an already-loaded Mihon catalogue extension into the generic comic engine.
 *
 * Kotatsu's existing Mihon repository remains the single owner of extension calls, chapter memo
 * restoration, URL resolution, image headers, and extension-specific getImage() transformations.
 * This adapter only translates the common work/chapter/page identities.
 */
internal class MihonComicSourceAdapter(
    private val source: MihonMangaSource,
    private val repository: MangaRepository,
) : ComicSourceAdapter, ComicPageContentProvider {

    init {
        require(!source.isNovel) { "Novel extensions cannot be registered as comic sources" }
    }

    private val sourceId = "mihon:${source.sourceId}"
    private val works = ConcurrentHashMap<ComicWork, Manga>()
    private val pagedRepository = repository as? PagedMangaRepository
    private val chapterRefs = ConcurrentHashMap<ComicChapter, ChapterRef>()
    private val pageRefs = ConcurrentHashMap<ComicPage, MangaPage>()

    override val descriptor = ComicSourceDescriptor(
        id = sourceId,
        name = source.displayName,
        kind = ComicSourceKind.MIHON_EXTENSION,
        enabled = true,
        trust = ComicSourceTrust.UNVERIFIED,
        language = source.language,
        homepage = (source.catalogueSource as? HttpSource)?.baseUrl?.takeIf { it.isNotBlank() },
        capabilities = buildSet {
            add(ComicSourceCapability.SEARCH)
            add(ComicSourceCapability.CHAPTERS)
            add(ComicSourceCapability.PAGES)
            if (pagedRepository != null) add(ComicSourceCapability.PAGINATION)
        },
    )

    override suspend fun search(query: String): List<ComicWork> {
        require(query.isNotBlank() && query.length <= MAX_QUERY_LENGTH)
        val mangas = repository.getList(
            offset = 0,
            order = SortOrder.RELEVANCE,
            filter = MangaListFilter(query = query),
        )
        return mangas.mapNotNull { manga ->
            val url = manga.url.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            ComicWork(sourceId, manga.title, url).also { work -> works[work] = manga }
        }
    }

    /**
     * Uses the repository's stateless one-based page API. The token is versioned and interpreted
     * only here; the engine additionally binds it to this source, query, and registry generation.
     */
    override suspend fun searchPage(
        query: String,
        continuationToken: String?,
    ): ComicAdapterSearchPage {
        require(query.isNotBlank() && query.length <= MAX_QUERY_LENGTH)
        val paged = pagedRepository
            ?: return super<ComicSourceAdapter>.searchPage(query, continuationToken)
        val pageNumber = parsePageToken(continuationToken)
        val result = paged.getListPage(
            pageNumber = pageNumber,
            order = SortOrder.RELEVANCE,
            filter = MangaListFilter(query = query),
        )
        val pageWorks = result.mangas.mapNotNull { manga ->
            val url = manga.url.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            ComicWork(sourceId, manga.title, url).also { work -> works[work] = manga }
        }
        val nextToken = if (result.hasNextPage && pageWorks.isNotEmpty() && pageNumber < MAX_PAGE_NUMBER) {
            "mihon:v1:${pageNumber + 1}"
        } else {
            null
        }
        return ComicAdapterSearchPage(
            works = pageWorks,
            nextToken = nextToken,
            totalCount = null,
        )
    }

    private fun parsePageToken(token: String?): Int {
        if (token == null) return 1
        val prefix = "mihon:v1:"
        require(token.startsWith(prefix)) { "Invalid Mihon pagination token" }
        val pageNumber = token.removePrefix(prefix).toIntOrNull()
            ?: error("Invalid Mihon pagination token")
        require(pageNumber in 2..MAX_PAGE_NUMBER) { "Mihon page number is out of range" }
        return pageNumber
    }

    override fun nativeManga(work: ComicWork): Manga? = works[work]

    override suspend fun chapters(work: ComicWork): List<ComicChapter> {
        require(work.sourceId == sourceId)
        val manga = works[work] ?: error("Mihon work is no longer available in this adapter session")
        val details = repository.getDetails(manga)
        works[work] = details
        return details.chapters.orEmpty().mapIndexed { index, chapter ->
            ComicChapter(
                sourceId = sourceId,
                workUrl = work.url,
                title = chapter.title?.takeIf { it.isNotBlank() } ?: "Chapter ${chapter.number}",
                url = chapter.url,
                ordinal = index,
            ).also { comicChapter ->
                chapterRefs[comicChapter] = ChapterRef(details, chapter)
            }
        }
    }

    override suspend fun pages(chapter: ComicChapter): List<ComicPage> {
        require(chapter.sourceId == sourceId)
        val ref = chapterRefs[chapter] ?: error("Mihon chapter is no longer available in this adapter session")
        return repository.getPages(ref.manga, ref.chapter).mapIndexed { index, page ->
            ComicPage(
                sourceId = sourceId,
                chapterUrl = chapter.url,
                url = page.url,
                index = index,
            ).also { comicPage ->
                pageRefs[comicPage] = page
            }
        }
    }

    override suspend fun loadPageContent(page: ComicPage): ComicPageContent {
        require(page.sourceId == sourceId)
        val nativePage = pageRefs[page] ?: error("Mihon page is no longer available in this adapter session")
        val resolvedUrl = repository.getPageUrl(nativePage)
        require(resolvedUrl.isNotBlank() && resolvedUrl.length <= MAX_URL_LENGTH) {
            "Mihon returned an invalid resolved image URL"
        }
        val response = repository.getImageStream(resolvedUrl, nativePage)
        try {
            // Match the native reader: getImage() owns its request construction, including any
            // stateful signing. Only ask for headers when the shared downloader must fetch bytes.
            currentCoroutineContext().ensureActive()
            val headers = if (response == null) {
                repository.getImageRequestHeaders(resolvedUrl, nativePage)
            } else {
                null
            }
            currentCoroutineContext().ensureActive()
            // A source-owned Response may have followed an HTTP redirect. The reader validates
            // that ComicPageContent.url describes the actual final response request URL.
            val contentUrl = response?.request?.url?.toString() ?: resolvedUrl
            require(contentUrl.isNotBlank() && contentUrl.length <= MAX_URL_LENGTH) {
                "Mihon returned an invalid final image response URL"
            }
            return ComicPageContent(
                url = contentUrl,
                headers = headers,
                response = response,
            )
        } catch (e: Throwable) {
            runCatching { response?.close() }
            throw e
        }
    }

    private data class ChapterRef(
        val manga: Manga,
        val chapter: MangaChapter,
    )

    private companion object {
        const val MAX_QUERY_LENGTH = 256
        const val MAX_PAGE_NUMBER = 10_000
        const val MAX_URL_LENGTH = 8192
    }
}
