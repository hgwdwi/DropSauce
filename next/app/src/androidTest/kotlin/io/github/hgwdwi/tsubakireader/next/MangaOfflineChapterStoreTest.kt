package io.github.hgwdwi.tsubakireader.next

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hgwdwi.tsubakireader.next.reader.MangaOfflineChapterStore
import io.github.hgwdwi.tsubakireader.next.reader.MangaReaderSession
import io.github.hgwdwi.tsubakireader.next.reader.MangaReaderStore
import io.github.hgwdwi.tsubakireader.next.reader.OfflineChapterImageUnavailableException
import io.github.hgwdwi.tsubakireader.next.reader.OfflineOnlyMangaSourceEngine
import io.github.hgwdwi.tsubakireader.next.source.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MangaOfflineChapterStoreTest {
    @Test fun completedChapterPersistsPageRefsAndReaderUsesOfflineImages() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val offline = MangaOfflineChapterStore(context)
        val reader = MangaReaderStore(context)
        val bytes = fixturePng()
        val requests = AtomicInteger()
        val engine = fixtureEngine { requests.incrementAndGet(); bytes }
        val session = fixtureSession(engine, "offline-persist")

        offline.delete(session.chapterKey)
        reader.clearCache()
        try {
            val report = offline.download(session)
            assertEquals(3, report.pageCount)
            assertFalse(report.alreadyDownloaded)
            assertTrue(offline.isDownloaded(session))
            assertEquals(session.pages, offline.loadPageRefs(session.chapterKey))

            val snapshot = offline.snapshot()
            assertEquals(1, snapshot.chapters.size)
            val saved = snapshot.chapters.single()
            assertEquals(session.source.id, saved.sourceId)
            assertEquals(session.source.name, saved.sourceName)
            assertEquals(session.revision, saved.sourceRevision)
            assertEquals(session.bookKey, saved.bookKey)
            assertEquals(session.bookTitle, saved.bookTitle)
            assertEquals(session.chapter.url, saved.chapterUrl)
            assertEquals(session.chapter.title, saved.chapterTitle)
            assertEquals(3, saved.pageCount)
            assertEquals(report.bytes, saved.bytes)
            assertEquals(report.bytes, snapshot.usedBytes)
            assertEquals(2L * 1024 * 1024 * 1024, snapshot.limitBytes)

            // A new store instance models an app/process restart; the files remain under filesDir.
            val reopened = MangaOfflineChapterStore(context)
            assertTrue(reopened.isDownloaded(session))
            reader.image(session, 0).recycle()
            reader.image(session, 2).recycle()
            assertEquals("Offline reader must not call the source engine again", 3, requests.get())
        } finally {
            offline.delete(session.chapterKey)
            reader.clearCache()
        }
    }

    @Test fun offlineOnlyReaderNeverFallsBackForMissingOrCorruptPages() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val offline = MangaOfflineChapterStore(context)
        val reader = MangaReaderStore(context)
        val bytes = fixturePng()
        val sourceRequests = AtomicInteger()
        val onlineEngine = fixtureEngine { sourceRequests.incrementAndGet(); bytes }
        val session = fixtureSession(onlineEngine, "offline-only-recovery")
        val offlineSession = session.copy(engine = OfflineOnlyMangaSourceEngine)
        val firstPage = File(context.filesDir, "manga-offline-v1/${session.chapterKey}/0.img")

        offline.delete(session.chapterKey)
        reader.clearCache()
        try {
            offline.download(session)
            assertEquals("Only the initial download may call the source engine", 3, sourceRequests.get())

            assertTrue("The fixture page must exist before simulating loss", firstPage.isFile)
            assertTrue(firstPage.delete())
            reader.clearCache()
            // An unrelated evictable cache entry must not mask a broken offline copy.
            val cachedPage = File(context.cacheDir, "manga-reader-v1/${session.cacheKey(0)}.img")
            cachedPage.parentFile!!.mkdirs()
            cachedPage.writeBytes(bytes)
            val missingFailure = runCatching { reader.image(offlineSession, 0).recycle() }.exceptionOrNull()
            assertTrue("Missing offline pages must raise the explicit recovery error",
                missingFailure is OfflineChapterImageUnavailableException)
            assertTrue(missingFailure?.message?.contains("重新下载") == true)
            assertEquals("An offline-only session must never fall back to the source", 3, sourceRequests.get())

            // Recreate a complete offline copy, then corrupt a still-present encoded image.
            offline.download(session)
            assertEquals(6, sourceRequests.get())
            firstPage.writeBytes(byteArrayOf(0, 1, 2, 3))
            assertTrue(firstPage.length() > 0L)
            reader.clearCache()
            val corruptFailure = runCatching { reader.image(offlineSession, 0).recycle() }.exceptionOrNull()
            assertTrue("Corrupt offline pages must raise the explicit recovery error",
                corruptFailure is OfflineChapterImageUnavailableException)
            assertTrue(corruptFailure?.message?.contains("重新下载") == true)
            assertEquals("Corrupt offline pages must not trigger a network request", 6, sourceRequests.get())
            assertFalse("A corrupt chapter must no longer be advertised as a valid offline copy",
                offline.isDownloaded(session.chapterKey))
            assertFalse("Only the corrupted page should be invalidated", firstPage.exists())
            assertArrayEquals("An intact offline page must remain readable",
                bytes, offline.readPage(session, 1))
            reader.image(offlineSession, 1).recycle()
            assertEquals(6, sourceRequests.get())

            // An online reader may recover the missing page without downloading
            // the other intact pages again.
            reader.image(session, 0).recycle()
            assertEquals(7, sourceRequests.get())
            reader.image(session, 1).recycle()
            assertEquals(7, sourceRequests.get())
        } finally {
            offline.delete(session.chapterKey)
            reader.clearCache()
        }
    }

    @Test fun failedChapterDownloadDoesNotPublishPartialOfflineChapter() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val offline = MangaOfflineChapterStore(context)
        val session = fixtureSession(fixtureEngine { page ->
            if (page.pageNumber == 1) error("fixture network failure")
            fixturePng()
        }, "offline-partial")
        offline.delete(session.chapterKey)
        try {
            val failure = runCatching { offline.download(session) }.exceptionOrNull()
            assertNotNull("A failed page must fail the chapter transaction", failure)
            assertFalse("A partial staging directory must not be visible as a download",
                offline.isDownloaded(session.chapterKey))
            assertNull(offline.loadPageRefs(session.chapterKey))
        } finally {
            offline.delete(session.chapterKey)
        }
    }

    @Test fun deletingOfflineChapterReturnsReaderToNetworkFallback() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val offline = MangaOfflineChapterStore(context)
        val reader = MangaReaderStore(context)
        val bytes = fixturePng()
        val requests = AtomicInteger()
        val session = fixtureSession(fixtureEngine { requests.incrementAndGet(); bytes }, "offline-delete")
        offline.delete(session.chapterKey)
        reader.clearCache()
        try {
            offline.download(session)
            assertEquals(3, requests.get())
            assertTrue(offline.delete(session.chapterKey))
            assertFalse(offline.isDownloaded(session.chapterKey))
            reader.clearCache()
            reader.image(session, 0).recycle()
            assertEquals("After deleting offline files, the reader should fetch from the source", 4, requests.get())
        } finally {
            offline.delete(session.chapterKey)
            reader.clearCache()
        }
    }

    private fun fixtureSession(engine: MangaSourceEngine, sourceId: String): MangaReaderSession {
        val source = SourceDescriptor(sourceId, "Offline fixture", "https://example.org", "{}", false)
        val chapter = MangaChapter("Offline chapter", "https://example.org/chapter/1", 0)
        return MangaReaderSession(
            source, "revision-1", engine, "Offline fixture book", "https://example.org/book",
            listOf(chapter), 0,
            (0..2).map { MangaPageRef(it, "https://example.org/page/$it.png", "https://example.org/book") }
        )
    }

    private fun fixtureEngine(fetch: suspend (MangaPageRef) -> ByteArray): MangaSourceEngine =
        object : MangaSourceEngine {
            override val engineId = "offline-fixture"
            override suspend fun test(source: SourceDescriptor): SourceTestReport = error("unused")
            override suspend fun search(source: SourceDescriptor, request: MangaSearchRequest): List<MangaSearchHit> = error("unused")
            override suspend fun loadDetail(source: SourceDescriptor, detailUrl: String): MangaDetail = error("unused")
            override suspend fun loadChapters(source: SourceDescriptor, detail: MangaDetail): List<MangaChapter> = error("unused")
            override suspend fun loadPages(source: SourceDescriptor, chapter: MangaChapter): List<MangaPageRef> = error("unused")
            override suspend fun fetchImage(source: SourceDescriptor, page: MangaPageRef): ByteArray = fetch(page)
        }

    private fun fixturePng(): ByteArray {
        val bitmap = Bitmap.createBitmap(32, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.CYAN) }
        return ByteArrayOutputStream().use { output ->
            try {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
                output.toByteArray()
            } finally {
                bitmap.recycle()
            }
        }
    }
}
