package org.koitharu.kotatsu.comic.source.cache

import org.koitharu.kotatsu.comic.source.ComicPage
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ComicOfflineChapterStoreTest {

    @get:Rule
    val directory = TemporaryFolder()

    private val scope = "source-id\nprivate-rule-config\ncdn.example"
    private val firstPage = ComicPage(
        sourceId = "custom-css:offline-test",
        chapterUrl = "https://library.example/chapter/1",
        url = "https://cdn.example/1.jpg",
        index = 0,
    )
    private val secondPage = firstPage.copy(url = "https://cdn.example/2.jpg", index = 1)
    private val jpegOne = byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 1, 2, 3)
    private val jpegTwo = byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 4, 5, 6)

    private fun store() = ComicOfflineChapterStore(directory.root)

    @Test
    fun pagesSurviveStoreRecreationAndChapterIsMarkedComplete() {
        val pages = listOf(firstPage, secondPage)
        store().putPage(firstPage, pages.size, scope, "image/jpeg", jpegOne)
        store().putPage(secondPage, pages.size, scope, "image/jpeg", jpegTwo)

        val reopened = store()
        assertArrayEquals(jpegOne, reopened.readPage(firstPage, pages.size, scope)?.bytes)
        assertArrayEquals(jpegTwo, reopened.readPage(secondPage, pages.size, scope)?.bytes)
        val snapshot = reopened.snapshot(pages, scope)
        assertEquals(2, snapshot.downloadedPages)
        assertEquals(2, snapshot.totalPages)
        assertEquals((jpegOne.size + jpegTwo.size).toLong(), snapshot.totalBytes)
        assertTrue(snapshot.isComplete)
    }

    @Test
    fun incompleteOrChangedPageListCannotBeReportedAsOfflineComplete() {
        val original = listOf(firstPage, secondPage)
        store().putPage(firstPage, original.size, scope, "image/jpeg", jpegOne)
        val partial = store().snapshot(original, scope)
        assertEquals(1, partial.downloadedPages)
        assertFalse(partial.isComplete)

        val changed = listOf(firstPage, secondPage.copy(url = "https://cdn.example/replaced.jpg"))
        val changedSnapshot = store().snapshot(changed, scope)
        assertEquals(1, changedSnapshot.downloadedPages)
        assertFalse(changedSnapshot.isComplete)
    }

    @Test
    fun sourceConfigurationIsPartOfTheOfflineIdentity() {
        val pages = listOf(firstPage, secondPage)
        store().putPage(firstPage, pages.size, scope, "image/jpeg", jpegOne)

        assertNull(store().readPage(firstPage, pages.size, "different-source-config"))
    }

    @Test
    fun tamperedPageIsRejectedAndRemovedFromTheVerifiedSnapshot() {
        val pages = listOf(firstPage)
        val offline = store()
        offline.putPage(firstPage, pages.size, scope, "image/jpeg", jpegOne)
        val stored = directory.root.walkTopDown().first { it.isFile && it.name.endsWith(".jpg") }
        stored.writeBytes(jpegTwo)

        assertNull(offline.readPage(firstPage, pages.size, scope))
        assertEquals(0, offline.snapshot(pages, scope).downloadedPages)
        assertFalse(offline.snapshot(pages, scope).isComplete)
    }

    @Test
    fun wrongMimeSignatureIsRejectedBeforeWriting() {
        val failure = runCatching {
            store().putPage(firstPage, 1, scope, "image/png", jpegOne)
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
        assertEquals(0L, store().totalBytes())
    }

    @Test
    fun deletingChapterRemovesOnlyItsSourceScopedCopy() {
        val offline = store()
        offline.putPage(firstPage, 1, scope, "image/jpeg", jpegOne)
        offline.putPage(firstPage.copy(sourceId = "custom-css:another"), 1, scope, "image/jpeg", jpegTwo)

        assertTrue(offline.deleteChapter(firstPage.sourceId, firstPage.chapterUrl, scope))
        assertNull(offline.readPage(firstPage, 1, scope))
        assertArrayEquals(
            jpegTwo,
            offline.readPage(firstPage.copy(sourceId = "custom-css:another"), 1, scope)?.bytes,
        )
    }

    @Test
    fun registeredChapterCanBeListedAndReadWithoutTheOriginalSourceConfiguration() {
        val pages = listOf(firstPage, secondPage)
        val offline = store()
        val chapterId = offline.registerChapter(
            pages = pages,
            sourceScope = scope,
            workUrl = "https://library.example/work/1?session=private",
            workTitle = "Offline Work",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )
        offline.putPage(firstPage, pages.size, scope, "image/jpeg", jpegOne)
        offline.putPage(secondPage, pages.size, scope, "image/jpeg", jpegTwo)

        val reopened = store()
        val record = reopened.listChapters().single()
        assertEquals(chapterId, record.id)
        assertEquals("Offline Work", record.workTitle)
        assertEquals("Chapter 1", record.chapterTitle)
        assertEquals(2, record.pages.size)
        assertEquals(2, record.downloadedPages)
        assertTrue(record.isComplete)
        assertTrue(record.pages.all { it.url.startsWith("offline://") })
        assertArrayEquals(jpegOne, reopened.readOfflinePage(chapterId, 0)?.bytes)
        assertArrayEquals(jpegTwo, reopened.readOfflinePage(chapterId, 1)?.bytes)
    }

    @Test
    fun offlineCatalogStoresOnlyUrlFingerprintsAndHashedSourceScope() {
        val pages = listOf(firstPage, secondPage)
        val offline = store()
        offline.registerChapter(
            pages = pages,
            sourceScope = "secret-rule-config-and-cookie-material",
            workUrl = "https://library.example/work/private-token",
            workTitle = "Private Work",
            chapterTitle = "Private Chapter",
            chapterOrdinal = 0,
        )
        offline.putPage(firstPage, pages.size, "secret-rule-config-and-cookie-material", "image/jpeg", jpegOne)

        val manifest = directory.root.walkTopDown().first { it.isFile && it.name == "manifest.json" }
            .readText(Charsets.UTF_8)
        assertFalse(manifest.contains("secret-rule-config-and-cookie-material"))
        assertFalse(manifest.contains("library.example"))
        assertFalse(manifest.contains("cdn.example"))
        assertTrue(manifest.contains("Private Work"))
    }

    @Test
    fun offlineReadingCheckpointSurvivesStoreRecreation() {
        val pages = listOf(firstPage, secondPage)
        val offline = store()
        val chapterId = offline.registerChapter(
            pages = pages,
            sourceScope = scope,
            workUrl = "https://library.example/work/1",
            workTitle = "Resume Work",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )
        pages.forEach { page ->
            offline.putPage(page, pages.size, scope, "image/jpeg", if (page.index == 0) jpegOne else jpegTwo)
        }

        assertTrue(offline.checkpointOfflinePage(chapterId, 1))
        assertEquals(1, store().listChapters().single().lastPageIndex)
    }

    @Test
    fun offlineChapterCanBeDeletedByOpaqueCatalogId() {
        val pages = listOf(firstPage)
        val offline = store()
        val chapterId = offline.registerChapter(
            pages = pages,
            sourceScope = scope,
            workUrl = "https://library.example/work/1",
            workTitle = "Delete Work",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )
        offline.putPage(firstPage, 1, scope, "image/jpeg", jpegOne)

        assertTrue(offline.deleteOfflineChapter(chapterId))
        assertTrue(offline.listChapters().isEmpty())
        assertNull(offline.readOfflinePage(chapterId, 0))
    }

    @Test
    fun boundedChapterCountEvictsTheOldestOtherChapter() {
        val bounded = ComicOfflineChapterStore(
            root = directory.root,
            maxTotalBytes = 1024 * 1024,
            maxChapterBytes = 512 * 1024,
            maxChapters = 1,
        )
        val other = firstPage.copy(
            sourceId = "custom-css:other-work",
            chapterUrl = "https://library.example/chapter/other",
            url = "https://cdn.example/other.jpg",
        )
        bounded.putPage(firstPage, 1, scope, "image/jpeg", jpegOne)
        bounded.putPage(other, 1, scope, "image/jpeg", jpegTwo)

        assertNull(bounded.readPage(firstPage, 1, scope))
        assertArrayEquals(jpegTwo, bounded.readPage(other, 1, scope)?.bytes)
        assertEquals(1, bounded.chapterCount())
    }

    @Test
    fun perChapterBudgetIncludesTheManifestAndRejectsOversizedChapter() {
        val bounded = ComicOfflineChapterStore(
            root = directory.root,
            maxTotalBytes = 1024 * 1024,
            maxChapterBytes = 128,
            maxChapters = 10,
        )

        val failure = runCatching {
            bounded.putPage(firstPage, 1, scope, "image/jpeg", jpegOne)
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
        assertNull(bounded.readPage(firstPage, 1, scope))
    }

    @Test
    fun auditRemovesTamperedPagesAndKeepsTheVerifiedChapterPages() {
        val pages = listOf(firstPage, secondPage)
        val offline = store()
        val chapterId = offline.registerChapter(
            pages = pages,
            sourceScope = scope,
            workUrl = "https://library.example/work/audit",
            workTitle = "Audit Work",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )
        offline.putPage(firstPage, pages.size, scope, "image/jpeg", jpegOne)
        offline.putPage(secondPage, pages.size, scope, "image/jpeg", jpegTwo)
        val storedFiles = directory.root.walkTopDown()
            .filter { it.isFile && it.name.endsWith(".jpg") }
            .toList()
        assertEquals(2, storedFiles.size)
        val corruptedPage = pages.single { page ->
            storedFiles.first().name.contains(ComicPageCacheKey.create(page, scope))
        }
        storedFiles.first().writeBytes(jpegOne + byteArrayOf(9))

        val report = offline.auditAndRepair()
        val record = offline.listChapters().single()

        assertEquals(1, report.removedCorruptPages)
        assertEquals(1, report.verifiedPages)
        assertEquals(1, record.downloadedPages)
        assertFalse(record.isComplete)
        assertNull(offline.readOfflinePage(chapterId, corruptedPage.index))
    }

    @Test
    fun auditRemovesOrphanFilesWithoutChangingVerifiedPages() {
        val offline = store()
        val chapterId = offline.registerChapter(
            pages = listOf(firstPage),
            sourceScope = scope,
            workUrl = "https://library.example/work/orphan",
            workTitle = "Orphan Work",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )
        offline.putPage(firstPage, 1, scope, "image/jpeg", jpegOne)
        val chapterDirectory = directory.root.listFiles().orEmpty().single { it.isDirectory }
        val orphan = java.io.File(chapterDirectory, "abandoned-stage.tmp")
        orphan.writeBytes(byteArrayOf(1, 2, 3))

        val report = offline.auditAndRepair()

        assertEquals(1, report.removedOrphanFiles)
        assertEquals(1, report.verifiedPages)
        assertFalse(orphan.exists())
        assertArrayEquals(jpegOne, offline.readOfflinePage(chapterId, 0)?.bytes)
    }

    @Test
    fun auditLeavesUnreadableManifestAndItsFilesUntouched() {
        val offline = store()
        offline.registerChapter(
            pages = listOf(firstPage),
            sourceScope = scope,
            workUrl = "https://library.example/work/unreadable",
            workTitle = "Unreadable Work",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )
        offline.putPage(firstPage, 1, scope, "image/jpeg", jpegOne)
        val chapterDirectory = directory.root.listFiles().orEmpty().single { it.isDirectory }
        val manifest = java.io.File(chapterDirectory, "manifest.json")
        val payload = chapterDirectory.listFiles().orEmpty().single { it.extension == "jpg" }
        manifest.writeText("{broken-json")

        val report = offline.auditAndRepair()

        assertEquals(1, report.unreadableManifests)
        assertTrue(manifest.isFile)
        assertArrayEquals(jpegOne, payload.readBytes())
    }

    @Test
    fun batchDeletionAcceptsOnlyOpaqueIdsAndCountsExistingChapters() {
        val offline = store()
        val firstId = offline.registerChapter(
            pages = listOf(firstPage),
            sourceScope = scope,
            workUrl = "https://library.example/work/first",
            workTitle = "First Work",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )
        val secondPage = firstPage.copy(
            sourceId = "custom-css:second",
            chapterUrl = "https://library.example/chapter/second",
            url = "https://cdn.example/second.jpg",
        )
        val secondId = offline.registerChapter(
            pages = listOf(secondPage),
            sourceScope = scope,
            workUrl = "https://library.example/work/second",
            workTitle = "Second Work",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )

        assertEquals(2, offline.deleteOfflineChapters(listOf(firstId, secondId, firstId, "../outside")))
        assertTrue(offline.listChapters().isEmpty())
    }

    @Test
    fun rejectsUnorderedAndDuplicatePageLists() {
        val failure = runCatching {
            store().snapshot(listOf(secondPage, firstPage), scope)
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
    }
}
