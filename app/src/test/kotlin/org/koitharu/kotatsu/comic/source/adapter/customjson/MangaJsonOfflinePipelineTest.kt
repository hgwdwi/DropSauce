package org.koitharu.kotatsu.comic.source.adapter.customjson

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.koitharu.kotatsu.comic.source.ComicSourceEngine
import org.koitharu.kotatsu.comic.source.cache.ComicOfflineChapterStore
import org.koitharu.kotatsu.comic.source.cache.ComicOfflineTestImages
import org.koitharu.kotatsu.comic.source.cache.ComicOfflineDownloadCoordinator
import org.koitharu.kotatsu.comic.source.cache.ComicPageCacheKey
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

/**
 * Source-neutral integration using actual JSON parser, registry, engine and offline store.
 * Injected transport and structural JPEG fixtures do not exercise Android raster decoding.
 */
class MangaJsonOfflinePipelineTest {
    @get:Rule val directory = TemporaryFolder()

    private val raw = """
        {"schemaVersion":1,"media":"manga-json","name":"Offline fixture",
         "baseUrl":"https://library.example/","searchEndpoint":"/search","searchParameter":"q",
         "search":{"rows":"items","title":"title","link":"url"},
         "chapters":{"rows":"items","title":"title","link":"url"},
         "pages":{"rows":"pages"},"cdn":"https://images.example/"}
    """.trimIndent()

    private fun bytes(index: Int) = ComicOfflineTestImages.jpeg(index + 1)

    private fun zipEntries(archive: ByteArray): Map<String, ByteArray> =
        linkedMapOf<String, ByteArray>().apply {
            ZipInputStream(ByteArrayInputStream(archive)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    put(entry.name, zip.readBytes())
                    zip.closeEntry()
                }
            }
        }

    @Test fun interruptedDownloadResumesAndRestoresWithoutSourceConfiguration() = runBlocking {
        val registry = MangaJsonRegistry(directory.newFolder("registry"))
        val entry = registry.setEnabled(registry.create(raw), true)
        val config = entry.config()
        val fetched = mutableListOf<Int>()
        var interrupt = true
        val adapter = MangaJsonAdapter(
            sourceId = entry.sourceId, name = config.name, base = config.base(),
            searchEndpoint = config.endpoint(), searchParameter = config.searchParameter,
            searchRules = config.search.rules(), chapterRules = config.chapters.rules(),
            pageRules = config.pages.rules(), cdn = config.imageCdn(), enabled = true,
            ensureSourceEnabled = { registry.requireEnabled(entry) }, allowed = { true },
            loadJson = { url -> when (url.encodedPath) {
                "/search" -> """{"items":[{"title":"Book","url":"/book?marker=private-token"}]}"""
                "/book" -> """{"items":[{"title":"Chapter","url":"/chapter"}]}"""
                "/chapter" -> """{"pages":["https://images.example/0.jpg","https://images.example/1.jpg"]}"""
                else -> error("Unexpected fixture path")
            } },
            loadImage = { url ->
                val index = url.pathSegments.last().substringBefore('.').toInt()
                fetched += index
                if (interrupt && index == 1) throw CancellationException("Fixture interruption")
                Response.Builder().request(Request.Builder().url(url).build())
                    .protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body(bytes(index).toResponseBody("image/jpeg".toMediaType())).build()
            },
        )
        val engine = ComicSourceEngine(listOf(adapter))
        val work = engine.search("fixture", listOf(entry.sourceId)).single().works.single()
        val chapter = engine.chapters(work).single()
        val pages = engine.pages(chapter)
        val store = ComicOfflineChapterStore(directory.newFolder("offline"))
        val scope = entry.cacheScope
        val id = store.registerChapter(pages = pages, sourceScope = scope,
            workUrl = work.url, workTitle = work.title, chapterTitle = chapter.title, chapterOrdinal = chapter.ordinal)

        suspend fun download() = ComicOfflineDownloadCoordinator(store).downloadChapter(
            pages = pages, sourceScope = scope, ensurePage = { page ->
                val content = requireNotNull(engine.loadPageContent(page))
                requireNotNull(content.response).use { response ->
                    assertEquals(page.url, content.url)
                    assertEquals("image/jpeg", response.body.contentType().toString())
                    store.putPage(page, pages.size, scope, "image/jpeg", response.body.bytes())
                }
            },
        )
        assertTrue(runCatching { download() }.exceptionOrNull() is CancellationException)
        assertEquals(listOf(0, 1), fetched)
        assertEquals(1, store.snapshot(pages, scope).downloadedPages)
        interrupt = false
        fetched.clear()
        assertTrue(download().isComplete)
        assertEquals(listOf(1), fetched)
        assertTrue(store.checkpointOfflinePage(id, 1))

        // Same URLs with a different source identity or configuration cannot reuse cached bytes.
        assertNull(store.readPage(pages.first(), pages.size, scope + "\nchanged"))
        assertNotEquals(ComicPageCacheKey.create(pages.first(), scope),
            ComicPageCacheKey.create(pages.first().copy(sourceId = "custom-css:other"), scope))

        // A revoked source cannot load even a previously issued live page.
        registry.setEnabled(entry, false)
        fetched.clear()
        assertTrue(runCatching { engine.loadPageContent(pages.first()) }.isFailure)
        assertTrue(fetched.isEmpty())

        val output = ByteArrayOutputStream()
        assertEquals(2, store.exportBackup(outputFactory = { output }).pages)
        val archive = output.toByteArray()
        val metadata = zipEntries(archive).filterKeys { it.endsWith(".json") }
            .values.joinToString("\n") { it.toString(Charsets.UTF_8) }
        assertFalse(metadata.contains("private-token"))
        assertFalse(metadata.contains("library.example"))
        assertFalse(metadata.contains("images.example"))
        assertFalse(metadata.contains(raw))

        val restored = ComicOfflineChapterStore(directory.newFolder("restored"))
        assertEquals(2, restored.restoreBackup(ByteArrayInputStream(archive)).restoredPages)
        assertTrue(restored.listChapters().single().isComplete)
        assertEquals(1, restored.listChapters().single().lastPageIndex)
        assertArrayEquals(bytes(0), restored.readOfflinePage(id, 0)?.bytes)
        assertArrayEquals(bytes(1), restored.readOfflinePage(id, 1)?.bytes)
        val cbz = ByteArrayOutputStream()
        restored.exportOfflineChapterAsCbz(id) { cbz }
        val entries = zipEntries(cbz.toByteArray())
        assertArrayEquals(bytes(0), entries["0001.jpg"])
        assertArrayEquals(bytes(1), entries["0002.jpg"])
    }
}
