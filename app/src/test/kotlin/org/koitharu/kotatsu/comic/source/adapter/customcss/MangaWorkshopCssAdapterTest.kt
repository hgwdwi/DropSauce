package org.koitharu.kotatsu.comic.source.adapter.customcss

import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.koitharu.kotatsu.comic.source.ComicChapter
import org.koitharu.kotatsu.comic.source.ComicPageContentLoader
import org.koitharu.kotatsu.comic.source.ComicSourceEngine
import org.koitharu.kotatsu.legado.MangaWorkshopOnline
import org.koitharu.kotatsu.legado.MangaWorkshopSource

class MangaWorkshopCssAdapterTest {

    private val source = MangaWorkshopSource.parse(
        MangaWorkshopSource.template.replace("example.invalid", "library.example"),
    )

    @Test
    fun searchPaginationSlicesHtmlResultsAndAdvancesOnlyWithExplicitPagePlaceholder() = kotlinx.coroutines.runBlocking {
        val pagedRaw = MangaWorkshopSource.template
            .replace("example.invalid", "library.example")
            .replace("/search?q={{key}}", "/search?q={{key}}&page={{page}}")
        val requestedPages = mutableListOf<Int>()
        val firstPageItems = (1..25).map { index ->
            MangaWorkshopSource.Item("Work $index", "https://library.example/work/$index")
        }
        val adapter = MangaWorkshopCssAdapter(
            sourceId = "custom-css:paged",
            raw = pagedRaw,
            cdnRaw = "",
            enabled = true,
            ensureSourceEnabled = {},
            allowed = { true },
            loadSearch = { _, query, pageNumber ->
                assertEquals("test", query)
                requestedPages += pageNumber
                if (pageNumber == 1) firstPageItems else emptyList()
            },
        )

        assertTrue(org.koitharu.kotatsu.comic.source.ComicSourceCapability.PAGINATION in adapter.descriptor.capabilities)

        val first = adapter.searchPage("test", null)
        assertEquals(20, first.works.size)
        assertEquals("css:v1:1:20", first.nextToken)

        val remainder = adapter.searchPage("test", first.nextToken)
        assertEquals(5, remainder.works.size)
        assertEquals("css:v1:2:0", remainder.nextToken)

        val emptyFinal = adapter.searchPage("test", remainder.nextToken)
        assertTrue(emptyFinal.works.isEmpty())
        assertNull(emptyFinal.nextToken)
        assertEquals(listOf(1, 1, 2), requestedPages)
    }

    @Test
    fun cssWithoutPagePlaceholderOnlyPaginatesWithinItsCurrentHtmlPage() = kotlinx.coroutines.runBlocking {
        val requestedPages = mutableListOf<Int>()
        val items = (1..25).map { index ->
            MangaWorkshopSource.Item("Work $index", "https://library.example/work/$index")
        }
        val adapter = MangaWorkshopCssAdapter(
            sourceId = "custom-css:single-page",
            raw = MangaWorkshopSource.template.replace("example.invalid", "library.example"),
            cdnRaw = "",
            enabled = true,
            ensureSourceEnabled = {},
            allowed = { true },
            loadSearch = { _, _, pageNumber ->
                requestedPages += pageNumber
                items
            },
        )

        val first = adapter.searchPage("test", null)
        val remainder = adapter.searchPage("test", first.nextToken)

        assertEquals(20, first.works.size)
        assertEquals("css:v1:1:20", first.nextToken)
        assertEquals(5, remainder.works.size)
        assertNull(remainder.nextToken)
        assertEquals(listOf(1, 1), requestedPages)
    }

    @Test
    fun pageContentUsesTheSourceOwnedBoundedResponse() = kotlinx.coroutines.runBlocking {
        val chapter = MangaWorkshopOnline.Chapter(
            source = source,
            url = "https://library.example/book/chapter/1",
            cdn = null,
            pages = listOf("https://library.example/images/1.jpg"),
        )
        val bytes = byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 0x01)
        val response = response(chapter.pages.single(), bytes)
        val adapter = MangaWorkshopCssAdapter(
            sourceId = "custom-css:test",
            raw = MangaWorkshopSource.template.replace("example.invalid", "library.example"),
            cdnRaw = "",
            enabled = true,
            ensureSourceEnabled = {},
            allowed = { true },
            loadChapter = { _, url, cdn -> chapter.copy(url = url, cdn = cdn) },
            loadImageResponse = { _, index ->
                assertEquals(0, index)
                response
            },
        )
        val comicChapter = ComicChapter(
            sourceId = "custom-css:test",
            workUrl = "https://library.example/book",
            title = "Chapter 1",
            url = chapter.url,
            ordinal = 0,
        )
        val page = adapter.pages(comicChapter).single()
        val loader = ComicPageContentLoader(ComicSourceEngine(listOf(adapter)))

        val content = loader.load(page)

        assertNotNull(content)
        assertEquals(page.url, content?.url)
        val loaded = requireNotNull(content?.response)
        loaded.use {
            assertEquals(page.url, it.request.url.toString())
            assertArrayEquals(bytes, it.body?.bytes())
        }
    }

    @Test
    fun cancellationAfterImageResponseCreationClosesTheResponse() = kotlinx.coroutines.runBlocking {
        val chapter = MangaWorkshopOnline.Chapter(
            source = source,
            url = "https://library.example/book/chapter/1",
            cdn = null,
            pages = listOf("https://library.example/images/1.jpg"),
        )
        val body = TrackingResponseBody()
        val response = response(chapter.pages.single(), body)
        val adapter = MangaWorkshopCssAdapter(
            sourceId = "custom-css:test",
            raw = MangaWorkshopSource.template.replace("example.invalid", "library.example"),
            cdnRaw = "",
            enabled = true,
            ensureSourceEnabled = {},
            allowed = { true },
            loadChapter = { _, url, cdn -> chapter.copy(url = url, cdn = cdn) },
            loadImageResponse = { _, _ ->
                currentCoroutineContext().cancel(CancellationException("test cancellation"))
                response
            },
        )
        val comicChapter = ComicChapter(
            sourceId = "custom-css:test",
            workUrl = "https://library.example/book",
            title = "Chapter 1",
            url = chapter.url,
            ordinal = 0,
        )
        val page = adapter.pages(comicChapter).single()

        val job = launch { adapter.loadPageContent(page) }
        job.join()

        assertTrue(job.isCancelled)
        assertTrue(body.closed.get())
    }

    @Test
    fun staleOrUnregisteredPageCannotBeFetched() = kotlinx.coroutines.runBlocking {
        val chapter = MangaWorkshopOnline.Chapter(
            source = source,
            url = "https://library.example/book/chapter/1",
            cdn = null,
            pages = listOf("https://library.example/images/1.jpg"),
        )
        val adapter = MangaWorkshopCssAdapter(
            sourceId = "custom-css:test",
            raw = MangaWorkshopSource.template.replace("example.invalid", "library.example"),
            cdnRaw = "",
            enabled = true,
            ensureSourceEnabled = {},
            allowed = { true },
            loadChapter = { _, url, cdn -> chapter.copy(url = url, cdn = cdn) },
            loadImageResponse = { _, _ -> error("Unregistered page must not start a request") },
        )

        val failure = runCatching {
            adapter.loadPageContent(
                org.koitharu.kotatsu.comic.source.ComicPage(
                    sourceId = "custom-css:test",
                    chapterUrl = chapter.url,
                    url = "https://library.example/images/not-listed.jpg",
                    index = 0,
                ),
            )
        }.exceptionOrNull()

        assertTrue(failure is IllegalStateException)
    }

    @Test
    fun revokedSourcePermissionClosesTheLoadedResponse() = kotlinx.coroutines.runBlocking {
        val chapter = MangaWorkshopOnline.Chapter(
            source = source,
            url = "https://library.example/book/chapter/1",
            cdn = null,
            pages = listOf("https://library.example/images/1.jpg"),
        )
        var allowed = true
        val body = TrackingResponseBody()
        val response = response(chapter.pages.single(), body)
        val adapter = MangaWorkshopCssAdapter(
            sourceId = "custom-css:test",
            raw = MangaWorkshopSource.template.replace("example.invalid", "library.example"),
            cdnRaw = "",
            enabled = true,
            ensureSourceEnabled = {},
            allowed = { allowed },
            loadChapter = { _, url, cdn -> chapter.copy(url = url, cdn = cdn) },
            loadImageResponse = { _, _ -> allowed = false; response },
        )
        val comicChapter = ComicChapter(
            sourceId = "custom-css:test",
            workUrl = "https://library.example/book",
            title = "Chapter 1",
            url = chapter.url,
            ordinal = 0,
        )
        val page = adapter.pages(comicChapter).single()

        val failure = runCatching { adapter.loadPageContent(page) }.exceptionOrNull()

        assertTrue(failure is IllegalStateException)
        assertTrue(body.closed.get())
    }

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

    private fun response(url: String, bytes: ByteArray): Response =
        response(url, bytes.toResponseBody("image/jpeg".toMediaType()))

    private fun response(url: String, body: ResponseBody): Response = Response.Builder()
        .request(Request.Builder().url(url).build())
        .protocol(Protocol.HTTP_1_1)
        .code(200)
        .message("OK")
        .body(body)
        .build()

}
