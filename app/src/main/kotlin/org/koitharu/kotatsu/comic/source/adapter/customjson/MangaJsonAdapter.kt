package org.koitharu.kotatsu.comic.source.adapter.customjson

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.HttpUrl
import okhttp3.FormBody
import okhttp3.Response
import java.util.UUID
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
import org.koitharu.kotatsu.legado.LegadoRedirectPolicy
import org.koitharu.kotatsu.legado.LegadoUrl
import org.koitharu.kotatsu.legado.MangaJsonResponse
import org.koitharu.kotatsu.legado.MangaWorkshopOnline
import org.koitharu.kotatsu.legado.MangaWorkshopSource

/**
 * Independently configured JSON API adapter. No script execution, automatic redirects,
 * credentials, arbitrary headers or dynamic endpoint generation. Not registered in UI yet.
 */
internal class MangaJsonAdapter(
    sourceId: String,
    name: String,
    private val base: HttpUrl,
    private val searchEndpoint: HttpUrl,
    private val searchParameter: String,
    private val searchRules: MangaJsonResponse.ListRules,
    private val chapterRules: MangaJsonResponse.ListRules,
    private val pageRules: MangaJsonResponse.PageRules,
    private val cdn: HttpUrl? = null,
    enabled: Boolean,
    private val ensureSourceEnabled: suspend () -> Unit,
    private val allowed: () -> Boolean,
    private val loadJson: suspend (HttpUrl) -> String = MangaWorkshopOnline::jsonDocument,
    private val loadImage: suspend (HttpUrl) -> Response = MangaWorkshopOnline::validatedImageResponse,
    private val htmlSearchRules: MangaWorkshopSource.ListRules? = null,
    private val htmlChapterRules: MangaWorkshopSource.ListRules? = null,
    private val htmlPageRules: MangaWorkshopSource.PageRules? = null,
    private val loadHtml: suspend (HttpUrl) -> String = MangaWorkshopOnline::html,
    private val searchMode: String = "query",
    private val loadForm: suspend (HttpUrl, FormBody, Boolean) -> String = MangaWorkshopOnline::postSearchDocument,
) : ComicSourceAdapter, ComicPageContentProvider {
    private val knownPages = LinkedHashSet<ComicPage>()
    private data class SearchSnapshot(val id: String, val query: String, val works: List<ComicWork>)
    private val searchGuard = Any()
    private var searchSnapshot: SearchSnapshot? = null
    private var searchGeneration = ""

    init {
        require(base.isHttps && base.username.isEmpty() && base.password.isEmpty() &&
            base.encodedQuery == null && base.fragment == null)
        require(base.host != "example.invalid" && !base.host.endsWith(".example.invalid"))
        checkDocument(searchEndpoint)
        MangaSearchRequest.validate(base, searchEndpoint, searchParameter, searchMode)
        require(searchRules.parentIdParameter == null && searchRules.carryIdParameter == null && searchRules.parentIdField == null)
        if (htmlSearchRules == null) MangaJsonResponse.validateEndpoint(base, searchRules)
        else MangaWorkshopSource.validateIdEndpoint(base, htmlSearchRules)
        if (htmlChapterRules == null) MangaJsonResponse.validateEndpoint(base, chapterRules)
        else MangaWorkshopSource.validateIdEndpoint(base, htmlChapterRules)
        if (htmlPageRules == null) MangaJsonResponse.validate(pageRules)
        else MangaWorkshopSource.validatedPageRules(htmlPageRules)
        cdn?.let {
            require(it.isHttps && it.username.isEmpty() && it.password.isEmpty() &&
                it.encodedPath == "/" && it.encodedQuery == null && it.fragment == null)
        }
    }

    override val descriptor = ComicSourceDescriptor(
        id = sourceId,
        name = name,
        kind = ComicSourceKind.CUSTOM_JSON,
        enabled = enabled,
        trust = ComicSourceTrust.USER_CONFIGURED,
        homepage = base.toString(),
        capabilities = setOf(ComicSourceCapability.SEARCH, ComicSourceCapability.CHAPTERS, ComicSourceCapability.PAGES,
            ComicSourceCapability.PAGINATION),
    )

    private fun checkDocument(url: HttpUrl) {
        require(url.isHttps && url.fragment == null && url.username.isEmpty() && url.password.isEmpty())
        require(LegadoRedirectPolicy.isSameOrigin(base, url))
    }

    private suspend fun ensureAvailable() {
        currentCoroutineContext().ensureActive()
        check(descriptor.enabled && allowed()) { "JSON comic source is disabled" }
        ensureSourceEnabled()
        currentCoroutineContext().ensureActive()
        check(allowed()) { "Comic operation is no longer active" }
    }

    private suspend fun document(url: HttpUrl, html: Boolean = false): String {
        checkDocument(url)
        ensureAvailable()
        val raw = if (html) loadHtml(url) else loadJson(url)
        ensureAvailable()
        return raw
    }

    override suspend fun search(query: String): List<ComicWork> {
        require(query.isNotBlank() && query.length <= 256 && query.none { it.isISOControl() })
        val url = MangaSearchRequest.build(base, searchEndpoint, searchParameter, searchMode, query)
        val html = htmlSearchRules != null
        val raw = if (searchMode == "form") {
            checkDocument(url)
            val form = MangaSearchRequest.form(base, searchEndpoint, searchParameter, query)
            ensureAvailable()
            val response = loadForm(url, form, html)
            ensureAvailable()
            response
        } else document(url, html)
        val result = if (htmlSearchRules == null) MangaJsonResponse.items(base, url, raw, searchRules, allowEmpty = true)
        else MangaWorkshopSource.mixedItems(base, raw, url.toString(), htmlSearchRules, allowEmpty = true)
        ensureAvailable()
        return result.map { ComicWork(descriptor.id, it.title, it.url) }
    }

    /** Page through one bounded, already fetched response. Continuation never issues another HTTP request. */
    override suspend fun searchPage(query: String, continuationToken: String?): ComicAdapterSearchPage {
        ensureAvailable()
        val result = if (continuationToken == null) {
            val generation = UUID.randomUUID().toString()
            synchronized(searchGuard) {
                searchGeneration = generation
                searchSnapshot = null
            }
            val works = search(query)
            ensureAvailable()
            val snapshot = SearchSnapshot(generation, query, works.toList())
            synchronized(searchGuard) {
                check(searchGeneration == generation) { "Search was superseded" }
                searchSnapshot = snapshot
                slice(snapshot, 0)
            }
        } else {
            synchronized(searchGuard) {
                val snapshot = requireNotNull(searchSnapshot) { "Search results expired" }
                require(snapshot.query == query)
                val prefix = snapshot.id + ":"
                require(continuationToken.startsWith(prefix))
                val offset = continuationToken.removePrefix(prefix).toIntOrNull() ?: error("Invalid search cursor")
                require(offset > 0 && offset % LOCAL_PAGE_SIZE == 0 && offset < snapshot.works.size)
                slice(snapshot, offset)
            }
        }
        ensureAvailable()
        return result
    }

    private fun slice(snapshot: SearchSnapshot, offset: Int): ComicAdapterSearchPage {
        val end = minOf(offset + LOCAL_PAGE_SIZE, snapshot.works.size)
        return ComicAdapterSearchPage(
            works = snapshot.works.subList(offset, end).toList(),
            nextToken = if (end < snapshot.works.size) "${snapshot.id}:$end" else null,
            totalCount = snapshot.works.size,
        )
    }

    override suspend fun chapters(work: ComicWork): List<ComicChapter> {
        require(work.sourceId == descriptor.id)
        val url = LegadoUrl.parse(work.url)
        checkDocument(url)
        // Reject missing or ambiguous parent IDs before sending a directory request.
        chapterRules.parentIdParameter?.let { org.koitharu.kotatsu.legado.MangaIdQuery.carriedId(url, it) }
        val result = if (htmlChapterRules == null) MangaJsonResponse.items(base, url, document(url), chapterRules)
        else MangaWorkshopSource.mixedItems(base, document(url, html = true), url.toString(), htmlChapterRules, allowEmpty = false)
        ensureAvailable()
        return result.mapIndexed { index, item ->
            ComicChapter(descriptor.id, work.url, item.title, item.url, index)
        }
    }

    override suspend fun pages(chapter: ComicChapter): List<ComicPage> {
        require(chapter.sourceId == descriptor.id)
        checkDocument(LegadoUrl.parse(chapter.workUrl))
        val url = LegadoUrl.parse(chapter.url)
        val result = if (htmlPageRules == null) MangaJsonResponse.pages(base, url, document(url), pageRules, cdn)
        else MangaWorkshopSource.mixedPages(base, document(url, html = true), url.toString(), htmlPageRules, cdn)
        ensureAvailable()
        val pages = result.mapIndexed { index, item -> ComicPage(descriptor.id, url.toString(), item, index) }
        synchronized(knownPages) {
            if (knownPages.size + pages.size > MAX_PAGE_REFERENCES) knownPages.clear()
            knownPages.addAll(pages)
        }
        return pages
    }

    override suspend fun loadPageContent(page: ComicPage): ComicPageContent {
        require(page.sourceId == descriptor.id)
        require(synchronized(knownPages) { page in knownPages }) { "Page not issued by this adapter" }
        val url = LegadoUrl.parse(page.url)
        require(url.isHttps && url.fragment == null &&
            (LegadoRedirectPolicy.isSameOrigin(base, url) ||
                (cdn != null && LegadoRedirectPolicy.isSameOrigin(cdn, url))))
        ensureAvailable()
        val response = loadImage(url)
        try {
            require(response.request.url == url)
            ensureAvailable()
            return ComicPageContent(url = page.url, response = response)
        } catch (e: Throwable) {
            runCatching { response.close() }
            throw e
        }
    }

    private companion object {
        const val MAX_PAGE_REFERENCES = 512
        const val LOCAL_PAGE_SIZE = 20
    }
}
