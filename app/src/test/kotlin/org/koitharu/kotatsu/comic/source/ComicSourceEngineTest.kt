package org.koitharu.kotatsu.comic.source

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ComicSourceEngineTest {

    @Test
    fun searchPreservesSelectionOrderAndCapsResultsPerSource() = runBlocking {
        val first = FakeAdapter("first", works = (1..25).map { work("first", it) })
        val second = FakeAdapter("second", works = listOf(work("second", 1)))
        val engine = ComicSourceEngine(listOf(first, second))

        val sections = engine.search("title", listOf("second", "first"))

        assertEquals(listOf("second", "first"), sections.map { it.source.id })
        assertEquals(1, sections[0].works.size)
        assertEquals(25, sections[1].totalCount)
        assertEquals(20, sections[1].works.size)
        assertEquals(listOf("title"), second.searchQueries)
        assertEquals(listOf("title"), first.searchQueries)
    }

    @Test
    fun legacyOneShotSourceWithOverTwentyResultsIsNotReportedOffline() = runBlocking {
        val adapter = FakeAdapter("legacy", works = (1..25).map { work("legacy", it) })
        val engine = ComicSourceEngine(listOf(adapter))

        val result = engine.searchPages("title", listOf("legacy")).single()

        assertEquals(null, result.failure)
        assertEquals(25, result.totalCount)
        assertEquals((1..20).map { work("legacy", it) }, result.works)
        assertEquals(null, result.next)
        assertEquals(listOf("title"), adapter.searchQueries)
    }

    @Test
    fun disabledSourceIsReportedWithoutCallingAdapter() = runBlocking {
        val disabled = FakeAdapter("disabled", enabled = false)
        val section = ComicSourceEngine(listOf(disabled)).search("title", listOf("disabled")).single()

        assertEquals(ComicSourceFailure.DISABLED, section.failure)
        assertTrue(section.works.isEmpty())
        assertTrue(disabled.searchQueries.isEmpty())
    }

    @Test
    fun oneSourceFailureDoesNotDiscardOtherSourceResults() = runBlocking {
        val broken = FakeAdapter("broken", searchFailure = IllegalStateException("offline"))
        val healthy = FakeAdapter("healthy", works = listOf(work("healthy", 1)))
        val sections = ComicSourceEngine(listOf(broken, healthy)).search("title", listOf("broken", "healthy"))

        assertEquals(ComicSourceFailure.REQUEST_FAILED, sections[0].failure)
        assertTrue(sections[0].works.isEmpty())
        assertEquals(listOf(work("healthy", 1)), sections[1].works)
        assertEquals(null, sections[1].failure)
    }

    @Test
    fun slowSourceTimesOutWithoutDiscardingFastSourceResults() = runBlocking {
        val slow = FakeAdapter("slow", searchDelayMs = 100)
        val fast = FakeAdapter("fast", works = listOf(work("fast", 1)))
        val engine = ComicSourceEngine(
            listOf(slow, fast),
            sourceSearchTimeoutMs = 10,
        )

        val sections = engine.search("title", listOf("slow", "fast"))

        assertEquals(ComicSourceFailure.TIMEOUT, sections[0].failure)
        assertTrue(sections[0].works.isEmpty())
        assertEquals(listOf(work("fast", 1)), sections[1].works)
    }

    @Test
    fun invalidSelectionsAreRejectedBeforeRequests() = runBlocking {
        val adapter = FakeAdapter("one")
        val engine = ComicSourceEngine(listOf(adapter))
        assertTrue(fails { engine.search(" ", listOf("one")) })
        assertTrue(fails { engine.search("ok", listOf("one", "one")) })
        assertTrue(fails { engine.search("ok", listOf("missing")) })
        assertTrue(adapter.searchQueries.isEmpty())
    }

    @Test
    fun cancellationIsNeverConvertedIntoSourceFailure() {
        val adapter = FakeAdapter("cancelled", searchFailure = CancellationException("cancel"))
        val failure = runCatching {
            runBlocking { ComicSourceEngine(listOf(adapter)).search("title", listOf("cancelled")) }
        }.exceptionOrNull()
        assertTrue(failure is CancellationException)
    }

    @Test
    fun chapterAndPageRequestsAreRoutedBySourceIdentity() = runBlocking {
        val work = work("one", 1)
        val chapter = ComicChapter("one", work.url, "Chapter 1", "https://one.example/chapter/1", 0)
        val page = ComicPage("one", chapter.url, "https://one.example/page/1.jpg", 0)
        val adapter = FakeAdapter("one", chapterResults = listOf(chapter), pageResults = listOf(page))
        val engine = ComicSourceEngine(listOf(adapter))

        assertEquals(listOf(chapter), engine.chapters(work))
        assertEquals(listOf(page), engine.pages(chapter))
        assertEquals(1, adapter.chapterCalls)
        assertEquals(1, adapter.pageCalls)
        assertTrue(fails { engine.chapters(work.copy(sourceId = "other")) })
    }

    @Test
    fun chapterPageAndImageContentOperationsAreBoundedBySourceTimeout() = runBlocking {
        val work = work("slow", 1)
        val chapter = ComicChapter("slow", work.url, "Chapter 1", "https://slow.example/chapter/1", 0)
        val page = ComicPage("slow", chapter.url, "https://slow.example/page/1.jpg", 0)
        val adapter = FakeAdapter(
            id = "slow",
            chapterResults = listOf(chapter),
            pageResults = listOf(page),
            chapterDelayMs = 100,
            pageDelayMs = 100,
            pageContentDelayMs = 100,
        )
        val engine = ComicSourceEngine(listOf(adapter), sourceOperationTimeoutMs = 5)

        val chapterFailure = runCatching { engine.chapters(work) }.exceptionOrNull()
        val pageFailure = runCatching { engine.pages(chapter) }.exceptionOrNull()
        val contentFailure = runCatching { engine.loadPageContent(page) }.exceptionOrNull()

        assertTrue(chapterFailure is ComicSourceOperationTimeoutException)
        assertTrue(pageFailure is ComicSourceOperationTimeoutException)
        assertTrue(contentFailure is ComicSourceOperationTimeoutException)
    }

    @Test
    fun callerCancellationIsNotConvertedIntoSourceTimeout() = runBlocking {
        val work = work("slow", 1)
        val chapter = ComicChapter("slow", work.url, "Chapter 1", "https://slow.example/chapter/1", 0)
        val adapter = FakeAdapter("slow", chapterResults = listOf(chapter), chapterDelayMs = 500)
        val engine = ComicSourceEngine(listOf(adapter), sourceOperationTimeoutMs = 1_000)

        val failure = runCatching {
            kotlinx.coroutines.withTimeout(10) { engine.chapters(work) }
        }.exceptionOrNull()

        assertTrue(failure is kotlinx.coroutines.TimeoutCancellationException)
    }

    @Test
    fun malformedPageOrderingIsRejected() = runBlocking {
        val work = work("one", 1)
        val chapter = ComicChapter("one", work.url, "Chapter 1", "https://one.example/chapter/1", 0)
        val adapter = FakeAdapter(
            "one",
            chapterResults = listOf(chapter),
            pageResults = listOf(
                ComicPage("one", chapter.url, "https://one.example/page/2.jpg", 1),
                ComicPage("one", chapter.url, "https://one.example/page/1.jpg", 0),
            ),
        )
        assertTrue(fails { ComicSourceEngine(listOf(adapter)).pages(chapter) })
    }

    @Test
    fun cancelledTimeoutScopeClosesAcquiredPageResponse() = runBlocking {
        val page = ComicPage("one", "https://one.example/chapter/1", "https://one.example/1.jpg", 0)
        val body = TrackingBody()
        val response = response(page.url, body)
        val adapter = FakeAdapter("one", contentProvider = {
            currentCoroutineContext().cancel(CancellationException("cancel after response creation"))
            ComicPageContent(page.url, response = response)
        })
        val failure = runCatching { ComicSourceEngine(listOf(adapter)).loadPageContent(page) }.exceptionOrNull()

        assertTrue(failure is CancellationException)
        assertTrue(body.closed)
    }

    @Test
    fun successfulPageResponseOwnershipTransfersToCaller() = runBlocking {
        val page = ComicPage("one", "https://one.example/chapter/1", "https://one.example/1.jpg", 0)
        val body = TrackingBody()
        val response = response(page.url, body)
        val adapter = FakeAdapter("one", contentProvider = { ComicPageContent(page.url, response = response) })
        val content = requireNotNull(ComicSourceEngine(listOf(adapter)).loadPageContent(page))

        assertTrue(content.response === response)
        assertTrue(!body.closed)
        content.response?.close()
        assertTrue(body.closed)
    }

    @Test
    fun invalidPageContentClosesAcquiredResponse() = runBlocking {
        val page = ComicPage("one", "https://one.example/chapter/1", "https://one.example/1.jpg", 0)
        val body = TrackingBody()
        val response = response(page.url, body)
        val adapter = FakeAdapter("one", contentProvider = { ComicPageContent("", response = response) })

        assertTrue(fails { ComicSourceEngine(listOf(adapter)).loadPageContent(page) })
        assertTrue(body.closed)
    }

    private class TrackingBody : ResponseBody() {
        var closed = false
            private set
        private val stream = object : ForwardingSource(Buffer().writeUtf8("image")) {
            override fun close() {
                closed = true
                super.close()
            }
        }.buffer()
        override fun contentType() = "image/jpeg".toMediaType()
        override fun contentLength() = 5L
        override fun source() = stream
    }

    private fun response(url: String, body: ResponseBody): Response = Response.Builder()
        .request(Request.Builder().url(url).build())
        .protocol(Protocol.HTTP_1_1)
        .code(200)
        .message("OK")
        .body(body)
        .build()

    private class FakeAdapter(
        id: String,
        enabled: Boolean = true,
        private val works: List<ComicWork> = emptyList(),
        private val chapterResults: List<ComicChapter> = emptyList(),
        private val pageResults: List<ComicPage> = emptyList(),
        private val searchFailure: Exception? = null,
        private val searchDelayMs: Long = 0,
        private val chapterDelayMs: Long = 0,
        private val pageDelayMs: Long = 0,
        private val pageContentDelayMs: Long = 0,
        private val contentProvider: (suspend () -> ComicPageContent)? = null,
    ) : ComicSourceAdapter, ComicPageContentProvider {
        override val descriptor = ComicSourceDescriptor(
            id = id,
            name = "Source $id",
            kind = ComicSourceKind.CUSTOM_CSS,
            enabled = enabled,
            trust = ComicSourceTrust.USER_CONFIGURED,
            capabilities = setOf(
                ComicSourceCapability.SEARCH,
                ComicSourceCapability.CHAPTERS,
                ComicSourceCapability.PAGES,
            ),
        )
        val searchQueries = mutableListOf<String>()
        var chapterCalls = 0
            private set
        var pageCalls = 0
            private set

        override suspend fun search(query: String): List<ComicWork> {
            searchQueries += query
            if (searchDelayMs > 0) delay(searchDelayMs)
            searchFailure?.let { throw it }
            return works
        }

        override suspend fun chapters(work: ComicWork): List<ComicChapter> {
            chapterCalls++
            if (chapterDelayMs > 0) delay(chapterDelayMs)
            return chapterResults
        }

        override suspend fun pages(chapter: ComicChapter): List<ComicPage> {
            pageCalls++
            if (pageDelayMs > 0) delay(pageDelayMs)
            return pageResults
        }

        override suspend fun loadPageContent(page: ComicPage): ComicPageContent {
            if (pageContentDelayMs > 0) delay(pageContentDelayMs)
            return contentProvider?.invoke() ?: ComicPageContent(url = page.url)
        }
    }

    private suspend fun fails(block: suspend () -> Unit): Boolean =
        try {
            block()
            false
        } catch (_: Exception) {
            true
        }

    private fun work(sourceId: String, number: Int) =
        ComicWork(sourceId, "Work $number", "https://$sourceId.example/work/$number")
}
