package org.koitharu.kotatsu.legado

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.buffer
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.koitharu.kotatsu.comic.source.ComicChapter
import org.koitharu.kotatsu.comic.source.ComicPage
import org.koitharu.kotatsu.comic.source.ComicPageContent
import org.koitharu.kotatsu.comic.source.ComicPageContentLoader
import org.koitharu.kotatsu.comic.source.ComicSourceEngine
import org.koitharu.kotatsu.comic.source.ComicWork
import org.koitharu.kotatsu.comic.source.adapter.customcss.MangaWorkshopCssAdapter
import org.koitharu.kotatsu.comic.source.cache.ComicOfflineChapterStore
import java.io.ByteArrayOutputStream
import java.io.File

/** Exercises the custom CSS source -> neutral page loader -> Android bitmap decoder path. */
@RunWith(AndroidJUnit4::class)
class MangaWorkshopComicImagePipelineInstrumentedTest {

    private val source = MangaWorkshopSource.parse(
        MangaWorkshopSource.template.replace("example.invalid", "library.example"),
    )

    @Test
    fun sourceOwnedPageResponseFlowsThroughComicLoaderAndAndroidDecoder() = runBlocking {
        val imageUrl = "https://library.example/images/1.png"
        val bytes = pngFixture()
        val response = response(imageUrl, bytes)
        val chapter = MangaWorkshopOnline.Chapter(
            source = source,
            url = "https://library.example/book/chapter/1",
            cdn = null,
            pages = listOf(imageUrl),
        )
        val adapter = MangaWorkshopCssAdapter(
            sourceId = "custom-css:instrumented",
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
        val work = ComicWork(
            sourceId = "custom-css:instrumented",
            title = "Fixture",
            url = "https://library.example/book",
        )
        val comicChapter = ComicChapter(
            sourceId = work.sourceId,
            workUrl = work.url,
            title = "Chapter 1",
            url = chapter.url,
            ordinal = 0,
        )
        val page = adapter.pages(comicChapter).single()
        val loader = ComicPageContentLoader(ComicSourceEngine(listOf(adapter)))
        val content = requireNotNull(loader.load(page))

        assertEquals(page.url, content.url)
        assertNotNull(content.response)
        val preview = MangaWorkshopOnline.image(content, maxSide = 1024)
        try {
            assertEquals(37, preview.width)
            assertEquals(23, preview.height)
            assertEquals(37, preview.bitmap.width)
            assertEquals(23, preview.bitmap.height)
            assertEquals(bytes.size, preview.bytes)
        } finally {
            preview.bitmap.recycle()
        }
    }

    @Test
    fun verifiedOfflinePageCanBeDecodedWithoutCallingTheSourceLoader() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "comic-offline-pipeline-test").apply {
            deleteRecursively()
            mkdirs()
        }
        val store = ComicOfflineChapterStore(root)
        val page = ComicPage(
            sourceId = "custom-css:offline-instrumented",
            chapterUrl = "https://library.example/offline-chapter",
            url = "https://library.example/offline-page.png",
            index = 0,
        )
        val bytes = pngFixture()
        try {
            store.putPage(page, 1, "offline-test-source-scope", "image/png", bytes)

            val cached = requireNotNull(store.readPage(page, 1, "offline-test-source-scope"))
            val asset = ComicPageAsset.fromBytes(cached.mime, cached.bytes)
            val decoded = MangaWorkshopOnline.decodePagePreview(asset, maxSide = 1024)

            assertTrue(decoded is MangaWorkshopOnline.PagePreview.BitmapPage)
            val image = (decoded as MangaWorkshopOnline.PagePreview.BitmapPage).image
            assertEquals(37, image.bitmap.width)
            assertEquals(23, image.bitmap.height)
            assertTrue(store.snapshot(listOf(page), "offline-test-source-scope").isComplete)
        } finally {
            store.clearAll()
        }
    }

    @Test
    fun indexedOfflineChapterCanBeOpenedAndDecodedWithoutSourceConfiguration() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "comic-offline-catalog-pipeline-test").apply {
            deleteRecursively()
            mkdirs()
        }
        val store = ComicOfflineChapterStore(root)
        val sourceScope = "private-source-rules-and-request-headers"
        val page = ComicPage(
            sourceId = "custom-css:offline-catalog-instrumented",
            chapterUrl = "https://library.example/chapter/signed-token",
            url = "https://cdn.example/page/signed-token.png",
            index = 0,
        )
        val bytes = pngFixture()
        try {
            val chapterId = store.registerChapter(
                pages = listOf(page),
                sourceScope = sourceScope,
                workUrl = "https://library.example/work/private-token",
                workTitle = "Offline fixture",
                chapterTitle = "Chapter 1",
                chapterOrdinal = 0,
            )
            store.putPage(page, 1, sourceScope, "image/png", bytes)

            // A new store instance represents a cold process start. No source adapter or raw rules
            // are reconstructed; the opaque chapter ID and page index are sufficient.
            val coldStore = ComicOfflineChapterStore(root)
            val record = coldStore.listChapters().single()
            assertEquals(chapterId, record.id)
            assertTrue(record.isComplete)
            assertTrue(record.pages.single().url.startsWith("offline://"))
            val cached = requireNotNull(coldStore.readOfflinePage(record.id, 0))
            val decoded = MangaWorkshopOnline.decodePagePreview(
                ComicPageAsset.fromBytes(cached.mime, cached.bytes),
                maxSide = 1024,
            )
            assertTrue(decoded is MangaWorkshopOnline.PagePreview.BitmapPage)
            val bitmap = (decoded as MangaWorkshopOnline.PagePreview.BitmapPage).image.bitmap
            try {
                assertEquals(37, bitmap.width)
                assertEquals(23, bitmap.height)
            } finally {
                bitmap.recycle()
            }
        } finally {
            store.clearAll()
        }
    }

    @Test
    fun decoderRejectsResponseForDifferentPageUrl() = runBlocking {
        val imageUrl = "https://library.example/images/1.png"
        val response = response(imageUrl, pngFixture())
        val content = ComicPageContent(
            url = "https://library.example/images/other.png",
            response = response,
        )

        val failure = runCatching { MangaWorkshopOnline.image(content) }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
    }

    @Test
    fun sourceOwnedResponseClosesWhenCancelledBeforeIoDispatch() = runBlocking {
        val url = "https://library.example/images/cancel.png"
        val body = TrackingBody(pngFixture(), null)
        val content = ComicPageContent(url, response = response(url, body))
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            cancel()
            MangaWorkshopOnline.readComicPageAsset(content)
        }
        job.join()
        assertTrue(job.isCancelled)
        assertTrue(body.closed)
    }

    @Test
    fun sourceOwnedResponseRejectsBytesBeyondDeclaredLengthAndCloses() = runBlocking {
        val url = "https://library.example/images/oversized.png"
        val body = TrackingBody(pngFixture(), 1)
        val content = ComicPageContent(url, response = response(url, body))
        assertTrue(runCatching { MangaWorkshopOnline.readComicPageAsset(content) }.isFailure)
        assertTrue(body.closed)
    }

    @Test
    fun sourceOwnedIllustrationRejectsTruncatedBodyAndCloses() = runBlocking {
        val url = "https://library.example/images/truncated.png"
        val bytes = pngFixture()
        val body = TrackingBody(bytes, bytes.size.toLong() + 1)
        val content = ComicPageContent(url, response = response(url, body))
        assertTrue(runCatching { MangaWorkshopOnline.readImageAsset(content) }.isFailure)
        assertTrue(body.closed)
    }

    private class TrackingBody(bytes: ByteArray, declared: Long?) : ResponseBody() {
        private val length = declared ?: bytes.size.toLong()
        var closed = false
            private set
        private val stream = object : ForwardingSource(Buffer().write(bytes)) {
            override fun close() {
                closed = true
                super.close()
            }
        }.buffer()

        override fun contentType() = "image/png".toMediaType()
        override fun contentLength(): Long = length
        override fun source(): BufferedSource = stream
    }

    private fun response(url: String, body: ResponseBody): Response = Response.Builder()
        .request(Request.Builder().url(url).build())
        .protocol(Protocol.HTTP_1_1)
        .code(200)
        .message("OK")
        .body(body)
        .build()

    @Test
    @Suppress("DEPRECATION")
    fun staticWebpSourceResponseDecodesAndRoundTripsOffline() = runBlocking {
        val bitmap = Bitmap.createBitmap(37, 23, Bitmap.Config.ARGB_8888)
        val encoded = ByteArrayOutputStream()
        try {
            bitmap.eraseColor(Color.BLUE)
            assertTrue(bitmap.compress(Bitmap.CompressFormat.WEBP, 100, encoded))
        } finally {
            bitmap.recycle()
        }
        val bytes = encoded.toByteArray()
        val url = "https://library.example/images/static.webp"
        val response = Response.Builder()
            .request(Request.Builder().url(url).build())
            .protocol(Protocol.HTTP_1_1)
            .code(200).message("OK")
            .body(bytes.toResponseBody("image/webp".toMediaType()))
            .build()
        val asset = MangaWorkshopOnline.readComicPageAsset(ComicPageContent(url, response = response))
        assertEquals("image/webp", asset.mime)
        assertEquals(37, asset.width)
        assertEquals(23, asset.height)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "comic-webp-pipeline-test").apply { deleteRecursively() }
        val store = ComicOfflineChapterStore(root)
        val page = ComicPage("custom-css:webp", "https://library.example/chapter/1", url, 0)
        try {
            store.putPage(page, 1, "webp-scope", asset.mime, asset.bytes)
            val cached = requireNotNull(store.readPage(page, 1, "webp-scope"))
            assertArrayEquals(bytes, cached.bytes)
            val preview = MangaWorkshopOnline.decodePagePreview(ComicPageAsset.fromBytes(cached.mime, cached.bytes))
            val decoded = (preview as MangaWorkshopOnline.PagePreview.BitmapPage).image.bitmap
            try {
                assertEquals(37, decoded.width)
                assertEquals(23, decoded.height)
            } finally {
                decoded.recycle()
            }
        } finally {
            store.clearAll()
        }
    }

    @Test
    @Suppress("DEPRECATION")
    fun mixedFormatChapterRestoresAndExportsOriginalPageBytes() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "comic-mixed-format-test").apply { deleteRecursively(); mkdirs() }
        val store = ComicOfflineChapterStore(File(root, "original"))
        val restored = ComicOfflineChapterStore(File(root, "restored"))
        val bitmap = Bitmap.createBitmap(37, 23, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(Color.BLUE)
            val formats = listOf("image/jpeg" to Bitmap.CompressFormat.JPEG,
                "image/png" to Bitmap.CompressFormat.PNG, "image/webp" to Bitmap.CompressFormat.WEBP)
            val pages = formats.indices.map { index ->
                ComicPage("custom-css:mixed", "https://library.example/chapter/1",
                    "https://library.example/images/$index", index)
            }
            val id = store.registerChapter(pages, "mixed-scope", "https://library.example/work/1",
                "Mixed formats", "Chapter 1", 0)
            val encoded = formats.mapIndexed { index, (mime, format) ->
                val output = ByteArrayOutputStream()
                assertTrue(bitmap.compress(format, 100, output))
                val bytes = output.toByteArray()
                val asset = ComicPageAsset.fromBytes(mime, bytes)
                store.putPage(pages[index], pages.size, "mixed-scope", asset.mime, asset.bytes)
                bytes
            }
            val archive = ByteArrayOutputStream()
            assertEquals(3, store.exportBackup(outputFactory = { archive }).pages)
            assertEquals(3, restored.restoreBackup(java.io.ByteArrayInputStream(archive.toByteArray())).restoredPages)
            assertTrue(restored.listChapters().single().isComplete)
            formats.forEachIndexed { index, (mime, _) ->
                val page = requireNotNull(restored.readOfflinePage(id, index))
                assertEquals(mime, page.mime)
                assertArrayEquals(encoded[index], page.bytes)
                val decoded = (MangaWorkshopOnline.decodePagePreview(
                    ComicPageAsset.fromBytes(page.mime, page.bytes),
                ) as MangaWorkshopOnline.PagePreview.BitmapPage).image.bitmap
                try {
                    assertEquals(37, decoded.width)
                    assertEquals(23, decoded.height)
                } finally { decoded.recycle() }
            }
            val cbz = ByteArrayOutputStream()
            restored.exportOfflineChapterAsCbz(id) { cbz }
            java.util.zip.ZipInputStream(java.io.ByteArrayInputStream(cbz.toByteArray())).use { zip ->
                listOf("0001.jpg", "0002.png", "0003.webp").forEachIndexed { index, name ->
                    assertEquals(name, zip.nextEntry?.name)
                    assertArrayEquals(encoded[index], zip.readBytes())
                    zip.closeEntry()
                }
                assertEquals("ComicInfo.xml", zip.nextEntry?.name)
            }
        } finally {
            bitmap.recycle()
            root.deleteRecursively()
        }
    }

    @Test
    fun mixedJsonSourceDecodesRealPngAndRestoresOfflineWithoutAdapter() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "comic-json-pipeline-test").apply { deleteRecursively(); mkdirs() }
        val store = ComicOfflineChapterStore(File(root, "original"))
        val restored = ComicOfflineChapterStore(File(root, "restored"))
        val registry = org.koitharu.kotatsu.comic.source.adapter.customjson.MangaJsonRegistry(File(root, "registry"))
        val raw = """
            {"schemaVersion":1,"media":"manga-json","name":"Fixture","baseUrl":"https://library.example/",
             "searchEndpoint":"/search","searchParameter":"q",
             "search":{"format":"html","rows":".book","title":"a","link":"a","idAttribute":"data-id",
                       "idEndpoint":"/book","idParameter":"book"},
             "chapters":{"rows":"items","title":"title","link":"id","idEndpoint":"/pages",
                         "idParameter":"chapter","parentIdParameter":"book","carryIdParameter":"series"},
             "pages":{"rows":"pages"}}
        """.trimIndent()
        val entry = registry.setEnabled(registry.create(raw), true)
        val config = entry.config()
        val bytes = pngFixture()
        var requests = 0
        try {
            val adapter = org.koitharu.kotatsu.comic.source.adapter.customjson.MangaJsonAdapter(
                sourceId = entry.sourceId, name = config.name, base = config.base(),
                searchEndpoint = config.endpoint(), searchParameter = config.searchParameter,
                searchRules = config.search.rules(), chapterRules = config.chapters.rules(),
                pageRules = config.pages.rules(), enabled = true,
                ensureSourceEnabled = { registry.requireEnabled(entry) }, allowed = { true },
                htmlSearchRules = config.search.htmlRules(),
                loadHtml = { url ->
                    assertEquals("/search", url.encodedPath)
                    """<div class="book"><a data-id="series-1">Fixture</a></div>"""
                },
                loadJson = { url ->
                    when (url.encodedPath) {
                        "/book" -> """{"items":[{"title":"Chapter","id":12}]}"""
                        "/pages" -> {
                            assertEquals("series-1", url.queryParameter("series"))
                            assertEquals("12", url.queryParameter("chapter"))
                            """{"pages":["/image.png"]}"""
                        }
                        else -> error("Unexpected URL")
                    }
                },
                loadImage = { url ->
                    requests++
                    response(url.toString(), bytes)
                },
            )
            val engine = ComicSourceEngine(listOf(adapter))
            val work = engine.searchPage(entry.sourceId, "fixture").works.single()
            registry.saveBook(entry, work)
            val chapter = engine.chapters(work).single()
            val pages = engine.pages(chapter)
            val page = pages.single()
            val asset = MangaWorkshopOnline.readComicPageAsset(
                requireNotNull(ComicPageContentLoader(engine).load(page)),
            )
            val preview = MangaWorkshopOnline.decodePagePreview(asset)
            val bitmap = (preview as MangaWorkshopOnline.PagePreview.BitmapPage).image.bitmap
            try {
                assertEquals(37, bitmap.width)
                assertEquals(23, bitmap.height)
                registry.checkpoint(entry, work, chapter, page)
            } finally { bitmap.recycle() }

            val id = store.registerChapter(pages, entry.cacheScope, work.url, work.title, chapter.title, chapter.ordinal)
            store.putPage(page, pages.size, entry.cacheScope, asset.mime, asset.bytes)
            registry.setEnabled(entry, false)
            assertTrue(runCatching { engine.loadPageContent(page) }.isFailure)
            assertEquals(1, requests)

            val backup = ByteArrayOutputStream()
            assertEquals(1, store.exportBackup(outputFactory = { backup }).pages)
            assertEquals(1, restored.restoreBackup(java.io.ByteArrayInputStream(backup.toByteArray())).restoredPages)
            val cached = requireNotNull(restored.readOfflinePage(id, 0))
            assertArrayEquals(bytes, cached.bytes)
            val cold = (MangaWorkshopOnline.decodePagePreview(ComicPageAsset.fromBytes(cached.mime, cached.bytes))
                as MangaWorkshopOnline.PagePreview.BitmapPage).image.bitmap
            try {
                assertEquals(37, cold.width)
                assertEquals(23, cold.height)
            } finally { cold.recycle() }
            assertEquals(1, requests)
        } finally {
            root.deleteRecursively()
        }
    }

    private fun pngFixture(): ByteArray {
        val bitmap = Bitmap.createBitmap(37, 23, Bitmap.Config.ARGB_8888)
        return try {
            bitmap.eraseColor(Color.BLUE)
            val output = ByteArrayOutputStream()
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
            output.toByteArray()
        } finally {
            bitmap.recycle()
        }
    }

    private fun response(url: String, bytes: ByteArray): Response = Response.Builder()
        .request(Request.Builder().url(url).build())
        .protocol(Protocol.HTTP_1_1)
        .code(200)
        .message("OK")
        .body(bytes.toResponseBody("image/png".toMediaType()))
        .build()

    @Test
    fun convertedBatchPersistsAndReadsThroughNeutralEngineOnlyAfterEnable() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(), "converted-manga-").toFile()
        val input = """
            [{"bookSourceName":"Converted fixture","bookSourceUrl":"https://library.example/",
              "bookSourceType":2,"searchUrl":"/search?q={{key}}",
              "ruleSearch":{"bookList":"@css:.book","name":"@css:a@text","bookUrl":"@css:a@href"},
              "ruleToc":{"chapterList":"@css:.chapter","chapterName":"@css:a@text","chapterUrl":"@css:a@href"},
              "ruleContent":{"content":"@css:.reader img@data-src"}}]
        """.trimIndent()
        val initial = LegadoSourcePreflight.inspect(input)
        val reviewed = MangaBatchConversionReview.inspect(initial)
        val registry = MangaWorkshopRegistry(root)
        var searchCalls = 0
        var directoryCalls = 0
        var pageCalls = 0
        var imageCalls = 0
        val bytes = pngFixture()
        fun engine(entry: MangaWorkshopRegistry.Entry): ComicSourceEngine {
            val adapter = MangaWorkshopCssAdapter(
                sourceId = org.koitharu.kotatsu.comic.source.mangaWorkshopComicSourceId(entry.id),
                raw = entry.raw, cdnRaw = entry.cdn, enabled = entry.enabled,
                ensureSourceEnabled = { MangaWorkshopRegistry(root).requireEnabled(entry) },
                allowed = { true },
                loadSearch = { source, query, page ->
                    searchCalls++
                    assertEquals(1, page)
                    MangaWorkshopSource.searchItems(source,
                        """<div class="book"><a href="/work/1">Converted work</a></div>""",
                        MangaWorkshopSource.searchUrl(source, query, page))
                },
                loadDirectory = { source, url ->
                    directoryCalls++
                    MangaWorkshopSource.chapterItems(source,
                        """<div class="chapter"><a href="/chapter/1">One</a></div>""", url)
                },
                loadChapter = { source, url, cdn ->
                    pageCalls++
                    MangaWorkshopOnline.Chapter(source, url, cdn,
                        MangaWorkshopSource.imagePages(source,
                            """<div class="reader"><img data-src="/images/1.png"></div>""", url, cdn))
                },
                loadImageResponse = { chapter, index ->
                    imageCalls++
                    response(chapter.pages[index], bytes)
                },
            )
            return ComicSourceEngine(listOf(adapter))
        }
        try {
            val result = registry.createDisabledBatch(MangaBatchConversionReview.selectedRaw(reviewed, initial))
            assertEquals(1, result.saved)
            assertEquals(0, result.duplicates)
            val cold = MangaWorkshopRegistry(root)
            val disabled = cold.list().single()
            assertFalse(disabled.enabled)
            val sourceId = org.koitharu.kotatsu.comic.source.mangaWorkshopComicSourceId(disabled.id)
            val disabledResult = engine(disabled).searchPage(sourceId, "fixture")
            assertEquals(org.koitharu.kotatsu.comic.source.ComicSourceFailure.DISABLED, disabledResult.failure)
            assertEquals(0, searchCalls)

            val enabled = cold.setEnabled(disabled, true)
            val reopened = MangaWorkshopRegistry(root).list().single()
            assertEquals(enabled, reopened)
            val online = engine(reopened)
            val work = online.search("fixture", listOf(sourceId)).single().works.single()
            assertEquals("Converted work", work.title)
            assertEquals(work, online.searchPage(sourceId, "fixture").works.single())
            val chapter = online.chapters(work).single()
            val page = online.pages(chapter).single()
            val content = requireNotNull(ComicPageContentLoader(online).load(page))
            val preview = MangaWorkshopOnline.image(content, maxSide = 1024)
            try {
                assertEquals(37, preview.bitmap.width)
                assertEquals(23, preview.bitmap.height)
            } finally { preview.bitmap.recycle() }
            assertEquals(2, searchCalls)
            assertEquals(1, directoryCalls)
            assertEquals(1, pageCalls)
            assertEquals(1, imageCalls)
            val book = cold.saveBook(reopened, MangaWorkshopSource.Item(work.title, work.url))
            val reopenedBook = MangaWorkshopRegistry(root).books(reopened).single()
            assertEquals(book, reopenedBook)

            cold.setEnabled(reopened, false)
            assertTrue(runCatching { online.chapters(work) }.isFailure)
            assertTrue(runCatching { online.pages(chapter) }.isFailure)
            assertTrue(runCatching { ComicPageContentLoader(online).load(page) }.isFailure)
            assertEquals(1, directoryCalls)
            assertEquals(1, pageCalls)
            assertEquals(1, imageCalls)
        } finally { root.deleteRecursively() }
    }
}
