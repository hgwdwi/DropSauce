package org.koitharu.kotatsu.comic.source.cache

import android.graphics.BitmapFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koitharu.kotatsu.comic.source.ComicPage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

@RunWith(AndroidJUnit4::class)
class ComicOfflineChapterStoreInstrumentedTest {

    private lateinit var root: File
    private val sourceScope = "rc43r-instrumented-source-scope"
    private val page = ComicPage(
        sourceId = "custom-css:rc43r-instrumented",
        chapterUrl = "https://reader.example/chapter/one",
        url = "https://cdn.example/page/one.jpg",
        index = 0,
    )
    private val jpegTemplate = java.util.Base64.getDecoder().decode(
        "/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAAgGBgcGBQgHBwcJCQgKDBQNDAsLDBkSEw8UHRofHh0aHBwgJC4nICIsIxwcKDcpLDAxNDQ0Hyc5PTgyPC4zNDL/wAALCAABAAEBAREA/8QAFAABAAAAAAAAAAAAAAAAAAAAAP/EABQQAQAAAAAAAAAAAAAAAAAAAAD/2gAIAQEAAD8AP//Z",
    )
    private fun jpeg(seed: Int): ByteArray {
        require(seed in 0..254)
        return ByteArray(jpegTemplate.size + 5).also { result ->
            jpegTemplate.copyInto(result, endIndex = 20)
            result[20] = 0xff.toByte()
            result[21] = 0xfe.toByte()
            result[22] = 0
            result[23] = 3
            result[24] = seed.toByte()
            jpegTemplate.copyInto(result, destinationOffset = 25, startIndex = 20)
        }
    }
    private val validJpeg = jpeg(1)
    private val sameLengthTamperedJpeg = jpeg(4)
    private val secondPage = page.copy(url = "https://cdn.example/page/two.jpg", index = 1)
    private val thirdPage = page.copy(url = "https://cdn.example/page/three.jpg", index = 2)
    private val secondValidJpeg = jpeg(7)

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        root = File(context.cacheDir, "rc43r-offline-store-instrumented").apply {
            deleteRecursively()
            mkdirs()
        }
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    @Test
    fun jpegFixtureDecodesWithAndroidBitmapFactory() {
        val bitmap = BitmapFactory.decodeByteArray(validJpeg, 0, validJpeg.size)
            ?: throw AssertionError("JPEG fixture could not be decoded by Android")
        try {
            assertEquals(1, bitmap.width)
            assertEquals(1, bitmap.height)
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun atomicEvictionAndDirectoryMetadataSyncWorkOnAndroid() {
        val store = ComicOfflineChapterStore(
            root = root,
            maxTotalBytes = 1024 * 1024,
            maxChapterBytes = 512 * 1024,
            maxChapters = 1,
        )
        val firstId = store.registerChapter(
            pages = listOf(page),
            sourceScope = sourceScope,
            workUrl = "https://reader.example/work/fsync-first",
            workTitle = "Filesystem Sync First",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )
        store.putPage(page, 1, sourceScope, "image/jpeg", validJpeg)

        val secondPage = page.copy(
            chapterUrl = "https://reader.example/chapter/fsync-second",
            url = "https://cdn.example/page/fsync-second.jpg",
        )
        val secondId = store.registerChapter(
            pages = listOf(secondPage),
            sourceScope = sourceScope,
            workUrl = "https://reader.example/work/fsync-second",
            workTitle = "Filesystem Sync Second",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )
        store.putPage(secondPage, 1, sourceScope, "image/jpeg", secondValidJpeg)

        assertNull(store.readOfflinePage(firstId, 0))
        assertArrayEquals(secondValidJpeg, store.readOfflinePage(secondId, 0)?.bytes)
        assertEquals(1, store.chapterCount())
        assertTrue(root.listFiles().orEmpty().none { it.name.startsWith(".eviction-txn-") })
    }

    @Test
    fun partiallyStagedUncommittedEvictionIsRecoveredOnAndroidFilesystem() {
        val store = ComicOfflineChapterStore(root)
        val firstPage = page.copy(
            sourceId = "custom-css:android-crash-a",
            chapterUrl = "https://reader.example/chapter/android-crash-a",
            url = "https://cdn.example/android-crash-a.jpg",
        )
        val secondPage = page.copy(
            sourceId = "custom-css:android-crash-b",
            chapterUrl = "https://reader.example/chapter/android-crash-b",
            url = "https://cdn.example/android-crash-b.jpg",
        )
        val firstId = store.registerChapter(
            pages = listOf(firstPage),
            sourceScope = sourceScope,
            workUrl = "https://reader.example/work/android-crash-a",
            workTitle = "Android Crash A",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )
        store.putPage(firstPage, 1, sourceScope, "image/jpeg", validJpeg)
        val secondId = store.registerChapter(
            pages = listOf(secondPage),
            sourceScope = sourceScope,
            workUrl = "https://reader.example/work/android-crash-b",
            workTitle = "Android Crash B",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )
        store.putPage(secondPage, 1, sourceScope, "image/jpeg", secondValidJpeg)

        val transaction = File(root, ".eviction-txn-android-partial")
        assertTrue(transaction.mkdir())
        Files.move(
            File(root, firstId).toPath(),
            File(transaction, firstId).toPath(),
            StandardCopyOption.ATOMIC_MOVE,
        )

        val reopened = ComicOfflineChapterStore(root)

        assertFalse(transaction.exists())
        assertArrayEquals(validJpeg, reopened.readOfflinePage(firstId, 0)?.bytes)
        assertArrayEquals(secondValidJpeg, reopened.readOfflinePage(secondId, 0)?.bytes)
        assertEquals(2, reopened.chapterCount())
    }

    @Test
    fun offlineResumeSkipsCorruptPageAndCheckpointsOnlyVerifiedPayloads() {
        val store = ComicOfflineChapterStore(root)
        val pages = listOf(page, secondPage, thirdPage)
        val chapterId = store.registerChapter(
            pages = pages,
            sourceScope = sourceScope,
            workUrl = "https://reader.example/work/resume-integrity",
            workTitle = "Resume Integrity",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )
        store.putPage(page, pages.size, sourceScope, "image/jpeg", validJpeg)
        store.putPage(thirdPage, pages.size, sourceScope, "image/jpeg", secondValidJpeg)
        assertTrue(store.checkpointOfflinePage(chapterId, 2))
        assertFalse(store.checkpointOfflinePage(chapterId, 1))
        store.putPage(secondPage, pages.size, sourceScope, "image/jpeg", sameLengthTamperedJpeg)

        val corruptPageFile = root.walkTopDown().single {
            it.isFile && it.name.contains(ComicPageCacheKey.create(secondPage, sourceScope))
        }
        corruptPageFile.writeBytes(validJpeg)

        assertFalse(store.checkpointOfflinePage(chapterId, 1))
        assertEquals(0, store.findNearestVerifiedOfflinePage(chapterId, 1))
        assertArrayEquals(validJpeg, store.readOfflinePage(chapterId, 0)?.bytes)
        assertNull(store.readOfflinePage(chapterId, 1))
        assertEquals(2, store.findNearestVerifiedOfflinePage(chapterId, 2) ?: -1)
    }

    @Test
    fun backupRestoresAcrossFreshAndroidStoreAndSurvivesColdReopen() {
        val source = ComicOfflineChapterStore(root)
        val pages = listOf(page, secondPage)
        val chapterId = source.registerChapter(
            pages = pages,
            sourceScope = sourceScope,
            workUrl = "https://reader.example/work/backup-restore",
            workTitle = "Android Backup Restore",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 1,
        )
        source.putPage(page, pages.size, sourceScope, "image/jpeg", validJpeg)
        source.putPage(secondPage, pages.size, sourceScope, "image/jpeg", secondValidJpeg)
        assertTrue(source.checkpointOfflinePage(chapterId, 1))

        val archive = ByteArrayOutputStream()
        val export = source.exportBackup(outputFactory = { archive })
        assertEquals(1, export.chapters)
        assertEquals(2, export.pages)

        // Restore under a fresh app-private directory, with no source engine/configuration.
        val restoredRoot = File(root, "fresh-install").apply { deleteRecursively() }
        val restored = ComicOfflineChapterStore(restoredRoot)
        val report = restored.restoreBackup(ByteArrayInputStream(archive.toByteArray()))

        assertEquals(1, report.importedChapters)
        assertEquals(0, report.skippedExistingChapters)
        assertEquals(2, report.restoredPages)
        val coldStore = ComicOfflineChapterStore(restoredRoot)
        val record = coldStore.listChapters().single()
        assertEquals(chapterId, record.id)
        assertEquals("Android Backup Restore", record.workTitle)
        assertEquals(1, record.lastPageIndex)
        assertTrue(record.isComplete)
        assertArrayEquals(validJpeg, coldStore.readOfflinePage(chapterId, 0)?.bytes)
        assertArrayEquals(secondValidJpeg, coldStore.readOfflinePage(chapterId, 1)?.bytes)
    }

    @Test
    fun committedOfflinePageSurvivesStoreRecreationAndRemainsReadable() {
        val store = ComicOfflineChapterStore(root)
        val chapterId = store.registerChapter(
            pages = listOf(page),
            sourceScope = sourceScope,
            workUrl = "https://reader.example/work/one",
            workTitle = "Instrumented Work",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )
        store.putPage(page, 1, sourceScope, "image/jpeg", validJpeg)

        val coldStore = ComicOfflineChapterStore(root)
        val record = coldStore.listChapters().single()

        assertEquals(chapterId, record.id)
        assertEquals(1, record.downloadedPages)
        assertTrue(record.isComplete)
        assertArrayEquals(validJpeg, coldStore.readOfflinePage(chapterId, 0)?.bytes)
    }

    @Test
    fun auditRemovesSameLengthTamperedPageAndKeepsVerifiedPageOnAndroid() {
        val store = ComicOfflineChapterStore(root)
        val pages = listOf(page, secondPage)
        val chapterId = store.registerChapter(
            pages = pages,
            sourceScope = sourceScope,
            workUrl = "https://reader.example/work/audit",
            workTitle = "Instrumented Audit Work",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )
        store.putPage(page, pages.size, sourceScope, "image/jpeg", validJpeg)
        store.putPage(secondPage, pages.size, sourceScope, "image/jpeg", secondValidJpeg)
        assertEquals(validJpeg.size, sameLengthTamperedJpeg.size)

        val corruptedPayload = root.walkTopDown().single {
            it.isFile && it.extension == "jpg" &&
                it.name.startsWith(ComicPageCacheKey.create(page, sourceScope))
        }
        corruptedPayload.writeBytes(sameLengthTamperedJpeg)

        val coldStore = ComicOfflineChapterStore(root)
        val report = coldStore.auditAndRepair()
        val record = coldStore.listChapters().single()

        assertEquals(1, report.removedCorruptPages)
        assertEquals(1, report.verifiedPages)
        assertEquals(1, record.downloadedPages)
        assertFalse(record.isComplete)
        assertNull(coldStore.readOfflinePage(chapterId, page.index))
        assertArrayEquals(secondValidJpeg, coldStore.readOfflinePage(chapterId, secondPage.index)?.bytes)
    }

    @Test
    fun auditRepairsCorruptPagesAndOrphansIdempotentlyOnAndroid() {
        val store = ComicOfflineChapterStore(root)
        val pages = listOf(page, secondPage)
        val chapterId = store.registerChapter(
            pages = pages,
            sourceScope = sourceScope,
            workUrl = "https://reader.example/work/audit-idempotent",
            workTitle = "Audit Idempotent",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )
        store.putPage(page, pages.size, sourceScope, "image/jpeg", validJpeg)
        store.putPage(secondPage, pages.size, sourceScope, "image/jpeg", secondValidJpeg)

        val corrupted = root.walkTopDown().single {
            it.isFile && it.name.contains(ComicPageCacheKey.create(page, sourceScope))
        }
        corrupted.writeBytes(sameLengthTamperedJpeg)
        val orphan = File(root, chapterId).resolve("orphan-audit.tmp")
            .apply { writeBytes(byteArrayOf(1, 2, 3)) }

        val first = store.auditAndRepair()
        assertEquals(1, first.chaptersScanned)
        assertEquals(1, first.verifiedPages)
        assertEquals(1, first.removedCorruptPages)
        assertEquals(1, first.removedOrphanFiles)
        assertEquals(0, first.unreadableManifests)
        assertFalse(orphan.exists())
        assertNull(store.readOfflinePage(store.listChapters().single().id, 0))
        assertArrayEquals(secondValidJpeg, store.readOfflinePage(store.listChapters().single().id, 1)?.bytes)

        val second = store.auditAndRepair()
        assertEquals(1, second.chaptersScanned)
        assertEquals(1, second.verifiedPages)
        assertEquals(0, second.removedCorruptPages)
        assertEquals(0, second.removedOrphanFiles)
        assertEquals(0, second.unreadableManifests)
    }

    @Test
    fun sameLengthPayloadTamperingIsNotReportedAsAnOfflineCompleteChapter() {
        val store = ComicOfflineChapterStore(root)
        val chapterId = store.registerChapter(
            pages = listOf(page),
            sourceScope = sourceScope,
            workUrl = "https://reader.example/work/one",
            workTitle = "Instrumented Work",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )
        store.putPage(page, 1, sourceScope, "image/jpeg", validJpeg)
        assertEquals(validJpeg.size, sameLengthTamperedJpeg.size)

        val payload = root.walkTopDown().first { it.isFile && it.extension == "jpg" }
        payload.writeBytes(sameLengthTamperedJpeg)

        val coldStore = ComicOfflineChapterStore(root)
        val record = coldStore.listChapters().single()

        assertEquals(0, record.downloadedPages)
        assertFalse(record.isComplete)
        assertNull(coldStore.readOfflinePage(chapterId, 0))
        assertFalse(coldStore.listChapters().single().isComplete)
    }
}
