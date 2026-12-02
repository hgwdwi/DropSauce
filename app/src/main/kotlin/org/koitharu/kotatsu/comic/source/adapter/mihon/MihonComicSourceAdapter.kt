package org.koitharu.kotatsu.comic.source.adapter.mihon

import eu.kanade.tachiyomi.source.online.HttpSource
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
        capabilities = setOf(
            ComicSourceCapability.SEARCH,
            ComicSourceCapability.CHAPTERS,
            ComicSourceCapability.PAGES,
        ),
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
        val headers = repository.getImageRequestHeaders(resolvedUrl, nativePage)
        val response = repository.getImageStream(resolvedUrl, nativePage)
        return ComicPageContent(
            url = resolvedUrl,
            headers = headers,
            response = response,
        )
    }

    private data class ChapterRef(
        val manga: Manga,
        val chapter: MangaChapter,
    )

    private companion object {
        const val MAX_QUERY_LENGTH = 256
        const val MAX_URL_LENGTH = 8192
    }
}
