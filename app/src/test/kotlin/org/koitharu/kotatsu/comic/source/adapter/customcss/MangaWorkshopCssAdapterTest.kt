package org.koitharu.kotatsu.comic.source.adapter.customcss

import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.Okio
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
        val trackingBody = TrackingResponseBody(byteArrayOf(1, 2, 3))
        val response = response(chapter.pages.single(), trackingBody)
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
        assertTrue(trackingBody.closed)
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

    private class TrackingResponseBody(bytes: ByteArray) : ResponseBody() {
        var closed = false
            private set
        private val upstream = Buffer().write(bytes)
        private val source = object : ForwardingSource(upstream) {
            override fun close() {
                closed = true
                super.close()
            }
        }
        private val buffered: BufferedSource = Okio.buffer(source)

        override fun contentType() = "image/jpeg".toMediaType()
        override fun contentLength() = upstream.size
        override fun source(): BufferedSource = buffered
    }
}
