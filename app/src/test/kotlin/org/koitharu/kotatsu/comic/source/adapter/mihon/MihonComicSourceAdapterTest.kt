package org.koitharu.kotatsu.comic.source.adapter.mihon

import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.koitharu.kotatsu.comic.source.ComicPageContentLoader
import org.koitharu.kotatsu.comic.source.ComicSourceEngine
import org.koitharu.kotatsu.comic.source.ComicSourceCapability
import org.koitharu.kotatsu.core.model.ContentWarning
import org.koitharu.kotatsu.core.parser.MangaRepository
import org.koitharu.kotatsu.core.parser.MangaRepositoryPage
import org.koitharu.kotatsu.core.parser.PagedMangaRepository
import org.koitharu.kotatsu.mihon.model.MihonMangaSource
import org.koitharu.kotatsu.mihon.model.toManga
import org.koitharu.kotatsu.mihon.model.toMangaChapter
import org.koitharu.kotatsu.parsers.model.Manga
import org.koitharu.kotatsu.parsers.model.MangaChapter
import org.koitharu.kotatsu.parsers.model.MangaListFilter
import org.koitharu.kotatsu.parsers.model.MangaListFilterCapabilities
import org.koitharu.kotatsu.parsers.model.MangaListFilterOptions
import org.koitharu.kotatsu.parsers.model.MangaPage
import org.koitharu.kotatsu.parsers.model.SortOrder

class MihonComicSourceAdapterTest {

    @Test
    fun searchUsesMihonRepositoryAndPreservesSourceIdentity() = kotlinx.coroutines.runBlocking {
        val source = source()
        val manga = manga(source)
        val repository = FakeRepository(source, listOf(manga))
        val adapter = MihonComicSourceAdapter(source, repository)

        val results = adapter.search("one piece")

        assertEquals("mihon:42", adapter.descriptor.id)
        assertEquals("Test Catalogue", adapter.descriptor.name)
        assertEquals("ja", adapter.descriptor.language)
        assertEquals("one piece", repository.lastFilter?.query)
        assertEquals(SortOrder.RELEVANCE, repository.lastOrder)
        assertEquals(1, results.size)
        assertEquals(manga.url, results.single().url)
        assertEquals("mihon:42", results.single().sourceId)
        assertEquals(manga, adapter.nativeManga(results.single()))
        assertNull(adapter.nativeManga(results.single().copy(url = "https://catalogue.example/other")))
    }

    @Test
    fun pagedSearchUsesStatelessMihonPagesAndPreservesNativeManga() = kotlinx.coroutines.runBlocking {
        val source = source()
        val firstManga = manga(source)
        val secondManga = manga(source).copy(url = "/manga/two", title = "Two")
        val repository = FakeRepository(
            source = source,
            results = listOf(firstManga),
            pagedResults = mapOf(
                1 to MangaRepositoryPage(listOf(firstManga), hasNextPage = true),
                2 to MangaRepositoryPage(listOf(secondManga), hasNextPage = false),
            ),
        )
        val adapter = MihonComicSourceAdapter(source, repository)

        assertTrue(ComicSourceCapability.PAGINATION in adapter.descriptor.capabilities)

        val first = adapter.searchPage("one piece", continuationToken = null)
        assertEquals("mihon:v1:2", first.nextToken)
        assertEquals(firstManga, adapter.nativeManga(first.works.single()))

        val second = adapter.searchPage("one piece", continuationToken = first.nextToken)
        assertNull(second.nextToken)
        assertEquals(secondManga, adapter.nativeManga(second.works.single()))
        assertEquals(listOf(1, 2), repository.requestedPageNumbers)
        assertEquals("one piece", repository.lastFilter?.query)
        assertEquals(SortOrder.RELEVANCE, repository.lastOrder)
    }

    @Test
    fun chaptersAndPagesAreMappedWithoutChangingTheirOrder() = kotlinx.coroutines.runBlocking {
        val source = source()
        val manga = manga(source)
        val chapter1 = chapter(source, "/chapter/1", "Chapter 1", 1f)
        val chapter2 = chapter(source, "/chapter/2", "Chapter 2", 2f)
        val details = manga.copy(chapters = listOf(chapter1, chapter2))
        val page1 = MangaPage(id = 1L, url = "mihon://resolve/1", preview = null, source = source)
        val page2 = MangaPage(id = 2L, url = "https://cdn.example/2.jpg", preview = null, source = source)
        val repository = FakeRepository(source, listOf(manga), details, mapOf(
            chapter1.url to listOf(page1),
            chapter2.url to listOf(page2),
        ))
        val adapter = MihonComicSourceAdapter(source, repository)
        val work = adapter.search("one").single()

        val chapters = adapter.chapters(work)
        assertEquals(listOf("/chapter/1", "/chapter/2"), chapters.map { it.url })
        assertEquals(listOf(0, 1), chapters.map { it.ordinal })

        val pages1 = adapter.pages(chapters[0])
        val pages2 = adapter.pages(chapters[1])
        assertEquals(listOf("mihon://resolve/1"), pages1.map { it.url })
        assertEquals(listOf("https://cdn.example/2.jpg"), pages2.map { it.url })
        assertEquals(0, pages1.single().index)
        assertEquals(0, pages2.single().index)
    }

    @Test
    fun sharedPageLoaderDelegatesResolvedUrlAndExtensionHeaders() = kotlinx.coroutines.runBlocking {
        val source = source()
        val manga = manga(source)
        val chapter = chapter(source, "/chapter/1", "Chapter 1", 1f)
        val details = manga.copy(chapters = listOf(chapter))
        val page = MangaPage(id = 7L, url = "mihon://resolve/7", preview = null, source = source)
        val headers = Headers.headersOf("Referer", "https://catalogue.example/")
        val repository = FakeRepository(
            source,
            listOf(manga),
            details,
            mapOf(chapter.url to listOf(page)),
            resolvedUrl = "https://cdn.example/image.jpg",
            imageHeaders = headers,
        )
        val adapter = MihonComicSourceAdapter(source, repository)
        val work = adapter.search("one").single()
        val comicChapter = adapter.chapters(work).single()
        val comicPage = adapter.pages(comicChapter).single()
        val loader = ComicPageContentLoader(ComicSourceEngine(listOf(adapter)))

        val content = loader.load(comicPage)

        assertEquals("https://cdn.example/image.jpg", content?.url)
        assertEquals(headers, content?.headers)
        assertNull(content?.response)
        assertEquals(1, repository.resolveCalls)
        assertEquals(1, repository.headerCalls)
        assertEquals(1, repository.streamCalls)
    }

    @Test
    fun extensionOwnedResponseUsesFinalRedirectUrlWithoutGeneratingFallbackHeaders() = kotlinx.coroutines.runBlocking {
        val source = source()
        val manga = manga(source)
        val chapter = chapter(source, "/chapter/1", "Chapter 1", 1f)
        val details = manga.copy(chapters = listOf(chapter))
        val nativePage = MangaPage(id = 9L, url = "https://cdn.example/image.jpg", preview = null, source = source)
        val finalUrl = "https://images-cdn.example/signed/final-image.jpg"
        val body = TrackingResponseBody()
        val response = Response.Builder()
            .request(Request.Builder().url(finalUrl).build())
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(body)
            .build()
        val repository = FakeRepository(
            source = source,
            results = listOf(manga),
            details = details,
            pagesByChapter = mapOf(chapter.url to listOf(nativePage)),
            resolvedUrl = "https://cdn.example/image.jpg",
            imageHeaders = Headers.headersOf("Referer", "https://catalogue.example/"),
            imageStreamResponse = response,
        )
        val adapter = MihonComicSourceAdapter(source, repository)
        val work = adapter.search("one").single()
        val page = adapter.pages(adapter.chapters(work).single()).single()
        val content = requireNotNull(ComicPageContentLoader(ComicSourceEngine(listOf(adapter))).load(page))

        try {
            assertEquals(finalUrl, content.url)
            assertTrue(content.response === response)
            assertNull(content.headers)
            assertEquals(1, repository.resolveCalls)
            assertEquals(1, repository.streamCalls)
            assertEquals(0, repository.headerCalls)
            assertTrue(!body.closed.get())
        } finally {
            content.response?.close()
        }
        assertTrue(body.closed.get())
    }

    @Test
    fun cancellationAfterMihonImageResponseCreationClosesTheResponse() = kotlinx.coroutines.runBlocking {
        val source = source()
        val manga = manga(source)
        val chapter = chapter(source, "/chapter/1", "Chapter 1", 1f)
        val details = manga.copy(chapters = listOf(chapter))
        val page = MangaPage(id = 8L, url = "https://cdn.example/image.jpg", preview = null, source = source)
        val body = TrackingResponseBody()
        val response = Response.Builder()
            .request(Request.Builder().url("https://cdn.example/image.jpg").build())
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(body)
            .build()
        val repository = FakeRepository(
            source = source,
            results = listOf(manga),
            details = details,
            pagesByChapter = mapOf(chapter.url to listOf(page)),
            imageStreamResponse = response,
            cancelAfterImageStream = true,
        )
        val adapter = MihonComicSourceAdapter(source, repository)
        val work = adapter.search("one").single()
        val comicChapter = adapter.chapters(work).single()
        val comicPage = adapter.pages(comicChapter).single()

        val job = launch { adapter.loadPageContent(comicPage) }
        job.join()

        assertTrue(job.isCancelled)
        assertTrue(body.closed.get())
        assertEquals(0, repository.headerCalls)
    }

    @Test
    fun novelExtensionsAreRejectedAsComicAdapters() {
        val novelSource = source(pkgName = "org.example.novelextension.ja.test")
        val failure = runCatching { MihonComicSourceAdapter(novelSource, FakeRepository(novelSource, emptyList(), details = manga(novelSource))) }
            .exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
    }

    private fun source(pkgName: String = "org.example.extension") = MihonMangaSource(
        catalogueSource = object : CatalogueSource {
            override val id = 42L
            override val name = "Test Catalogue"
            override val lang = "ja"
            override val supportsLatest = true
        },
        pkgName = pkgName,
        contentWarning = ContentWarning.SAFE,
    )

    private fun manga(source: MihonMangaSource): Manga = SManga.create().apply {
        url = "/manga/one"
        title = "One"
    }.toManga(source)

    private fun chapter(source: MihonMangaSource, url: String, title: String, number: Float): MangaChapter =
        eu.kanade.tachiyomi.source.model.SChapter.create().apply {
            this.url = url
            name = title
            chapter_number = number
        }.toMangaChapter(source)

    private class TrackingResponseBody : ResponseBody() {
        val closed = AtomicBoolean(false)
        private val bufferedSource = object : ForwardingSource(Buffer().writeUtf8("image")) {
            override fun close() {
                closed.set(true)
                super.close()
            }
        }.buffer()

        override fun contentType() = "image/jpeg".toMediaType()
        override fun contentLength() = 5L
        override fun source() = bufferedSource
    }

    private class FakeRepository(
        override val source: org.koitharu.kotatsu.parsers.model.MangaSource,
        private val results: List<Manga>,
        private val details: Manga = results.firstOrNull() ?: error("Test requires a manga"),
        private val pagesByChapter: Map<String, List<MangaPage>> = emptyMap(),
        private val resolvedUrl: String = "https://cdn.example/image.jpg",
        private val imageHeaders: Headers? = null,
        private val pagedResults: Map<Int, MangaRepositoryPage> = emptyMap(),
        private val imageStreamResponse: Response? = null,
        private val cancelAfterImageStream: Boolean = false,
    ) : MangaRepository, PagedMangaRepository {
        var lastFilter: MangaListFilter? = null
        var lastOrder: SortOrder? = null
        var resolveCalls = 0
        var headerCalls = 0
        var streamCalls = 0
        val requestedPageNumbers = mutableListOf<Int>()

        override val sortOrders: Set<SortOrder> = setOf(SortOrder.POPULARITY, SortOrder.RELEVANCE)
        override var defaultSortOrder: SortOrder = SortOrder.POPULARITY
        override val filterCapabilities = MangaListFilterCapabilities()

        override suspend fun getList(offset: Int, order: SortOrder?, filter: MangaListFilter?): List<Manga> {
            lastFilter = filter
            lastOrder = order
            return if (offset == 0) results else emptyList()
        }

        override suspend fun getListPage(
            pageNumber: Int,
            order: SortOrder?,
            filter: MangaListFilter?,
        ): MangaRepositoryPage {
            requestedPageNumbers += pageNumber
            lastFilter = filter
            lastOrder = order
            return pagedResults[pageNumber] ?: MangaRepositoryPage(emptyList(), hasNextPage = false)
        }

        override suspend fun getDetails(manga: Manga): Manga = details

        override suspend fun getPages(manga: Manga, chapter: MangaChapter): List<MangaPage> =
            pagesByChapter[chapter.url].orEmpty()

        override suspend fun getPageUrl(page: MangaPage): String {
            resolveCalls++
            return resolvedUrl
        }

        override suspend fun getImageRequestHeaders(imageUrl: String, page: MangaPage): Headers? {
            headerCalls++
            return imageHeaders
        }

        override suspend fun getImageStream(pageUrl: String, page: MangaPage): Response? {
            streamCalls++
            if (cancelAfterImageStream) {
                currentCoroutineContext().cancel(CancellationException("test cancellation"))
            }
            return imageStreamResponse
        }

        override suspend fun getFilterOptions(): MangaListFilterOptions = error("Not used in this test")

        override suspend fun getRelated(seed: Manga): List<Manga> = emptyList()
    }
}
