package org.koitharu.kotatsu.comic.source.cache

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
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
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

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
    private val thirdPage = firstPage.copy(url = "https://cdn.example/3.jpg", index = 2)
    private val jpegOne = byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 1, 2, 3)
    private val jpegTwo = byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 4, 5, 6)

    private fun store() = ComicOfflineChapterStore(directory.root)

    @Test
    fun storageBudgetReportsTheConfiguredOfflineComicLimit() {
        val configuredBudget = 2_048L
        val configuredStore = ComicOfflineChapterStore(
            root = directory.newFolder("configured-budget"),
            maxTotalBytes = configuredBudget,
            maxChapterBytes = 1_024L,
            maxChapters = 10,
        )

        assertEquals(configuredBudget, configuredStore.storageBudgetBytes())
        assertEquals(1_024L * 1_024L * 1_024L, store().storageBudgetBytes())
    }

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
    fun offlineResumeChoosesNearestVerifiedPageAndRepairsCorruptEntries() {
        val pages = listOf(firstPage, secondPage, thirdPage)
        val offline = store()
        val chapterId = offline.registerChapter(
            pages = pages,
            sourceScope = scope,
            workUrl = "https://library.example/work/resume-fallback",
            workTitle = "Resume Fallback",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )
        pages.forEach { page ->
            offline.putPage(
                page,
                pages.size,
                scope,
                "image/jpeg",
                when (page.index) {
                    0 -> jpegOne
                    1 -> jpegTwo
                    else -> byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 7, 8, 9)
                },
            )
        }

        assertEquals(1, offline.findNearestVerifiedOfflinePage(chapterId, 1))
        val middlePageFile = directory.root.walkTopDown().single {
            it.isFile && it.name.contains(ComicPageCacheKey.create(secondPage, scope))
        }
        middlePageFile.writeBytes(jpegOne)

        // The two intact neighbors are equally close; the earlier page wins deterministically.
        assertEquals(0, offline.findNearestVerifiedOfflinePage(chapterId, 1))
        assertEquals(2, offline.listChapters().single().downloadedPages)
        assertNull(offline.readOfflinePage(chapterId, 1))
    }

    @Test
    fun offlineCheckpointRejectsMissingOrCorruptPages() {
        val pages = listOf(firstPage, secondPage, thirdPage)
        val offline = store()
        val chapterId = offline.registerChapter(
            pages = pages,
            sourceScope = scope,
            workUrl = "https://library.example/work/checkpoint-verified",
            workTitle = "Checkpoint Verified",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )
        offline.putPage(firstPage, pages.size, scope, "image/jpeg", jpegOne)
        offline.putPage(thirdPage, pages.size, scope, "image/jpeg", jpegTwo)

        assertTrue(offline.checkpointOfflinePage(chapterId, 2))
        assertFalse(offline.checkpointOfflinePage(chapterId, 1))
        assertEquals(2, offline.listChapters().single().lastPageIndex)

        val lastPageFile = directory.root.walkTopDown().single {
            it.isFile && it.name.contains(ComicPageCacheKey.create(thirdPage, scope))
        }
        lastPageFile.writeBytes(jpegOne)

        assertFalse(offline.checkpointOfflinePage(chapterId, 2))
        assertEquals(2, offline.listChapters().single().lastPageIndex)
        assertEquals(0, offline.findNearestVerifiedOfflinePage(chapterId, 2))
    }

    @Test
    fun offlineResumeReturnsNullWhenNoVerifiedPageExists() {
        val offline = store()
        val chapterId = offline.registerChapter(
            pages = listOf(firstPage, secondPage),
            sourceScope = scope,
            workUrl = "https://library.example/work/no-resume-page",
            workTitle = "No Resume Page",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )

        assertNull(offline.findNearestVerifiedOfflinePage(chapterId, 0))
        assertFalse(offline.checkpointOfflinePage(chapterId, 0))
        assertEquals(0, offline.listChapters().single().downloadedPages)
    }

    @Test
    fun readingCheckpointNeverEvictsAnotherOfflineChapter() {
        val root = directory.newFolder("checkpoint-no-eviction-root")
        val offline = ComicOfflineChapterStore(root)
        val pages = (0..10).map { index ->
            firstPage.copy(url = "https://cdn.example/checkpoint/$index.jpg", index = index)
        }
        val chapterId = offline.registerChapter(
            pages = pages,
            sourceScope = scope,
            workUrl = "https://library.example/work/checkpoint-main",
            workTitle = "Checkpoint Main",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )
        pages.forEach { page ->
            offline.putPage(page, pages.size, scope, "image/jpeg", jpegOne)
        }

        val otherPage = firstPage.copy(
            sourceId = "custom-css:checkpoint-protected",
            chapterUrl = "https://library.example/chapter/checkpoint-protected",
            url = "https://cdn.example/checkpoint-protected.jpg",
        )
        val otherId = offline.registerChapter(
            pages = listOf(otherPage),
            sourceScope = scope,
            workUrl = "https://library.example/work/checkpoint-protected",
            workTitle = "Checkpoint Protected",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )
        offline.putPage(otherPage, 1, scope, "image/jpeg", jpegTwo)
        val exactCapacity = offline.totalBytes()
        val bounded = ComicOfflineChapterStore(
            root = root,
            maxTotalBytes = exactCapacity,
            maxChapterBytes = exactCapacity,
            maxChapters = 10,
        )

        // Changing lastPageIndex from 0 to 10 grows the manifest by one byte.
        assertFalse(bounded.checkpointOfflinePage(chapterId, 10))
        assertEquals(2, bounded.chapterCount())
        assertArrayEquals(jpegTwo, bounded.readOfflinePage(otherId, 0)?.bytes)
        assertEquals(
            0,
            bounded.listChapters().single { it.id == chapterId }.lastPageIndex,
        )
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
    fun evictionRestoresEarlierChaptersWhenStagingAnotherVictimFails() {
        val root = directory.newFolder("eviction-rollback-root")
        val probeRoot = directory.newFolder("eviction-rollback-probe")
        val source = ComicOfflineChapterStore(root)
        val pageA = firstPage.copy(
            sourceId = "custom-css:eviction-a",
            chapterUrl = "https://library.example/chapter/eviction-a",
            url = "https://cdn.example/eviction-a.jpg",
        )
        val pageB = firstPage.copy(
            sourceId = "custom-css:eviction-b",
            chapterUrl = "https://library.example/chapter/eviction-b",
            url = "https://cdn.example/eviction-b.jpg",
        )
        val incomingPage = firstPage.copy(
            sourceId = "custom-css:eviction-incoming",
            chapterUrl = "https://library.example/chapter/eviction-incoming",
            url = "https://cdn.example/eviction-incoming.jpg",
        )

        fun registerAndWrite(
            target: ComicOfflineChapterStore,
            page: ComicPage,
            work: String,
            bytes: ByteArray,
        ): String {
            val id = target.registerChapter(
                pages = listOf(page),
                sourceScope = scope,
                workUrl = "https://library.example/work/$work",
                workTitle = work,
                chapterTitle = "Chapter 1",
                chapterOrdinal = 0,
            )
            target.putPage(page, 1, scope, "image/jpeg", bytes)
            return id
        }

        val firstId = registerAndWrite(source, pageA, "Eviction A", jpegOne)
        val secondId = registerAndWrite(source, pageB, "Eviction B", jpegTwo)
        assertTrue(File(root, firstId).setLastModified(1_000L))
        assertTrue(File(root, secondId).setLastModified(2_000L))

        val probe = ComicOfflineChapterStore(probeRoot)
        val incomingId = probe.registerChapter(
            pages = listOf(incomingPage),
            sourceScope = scope,
            workUrl = "https://library.example/work/Eviction Incoming",
            workTitle = "Eviction Incoming",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )
        val incomingBytes = File(probeRoot, incomingId).walkTopDown()
            .filter(File::isFile).sumOf(File::length)
        val secondChapterBytes = File(root, secondId).walkTopDown()
            .filter(File::isFile).sumOf(File::length)
        val budget = incomingBytes + secondChapterBytes - 1L
        assertTrue(budget > incomingBytes)

        var moveCalls = 0
        val bounded = ComicOfflineChapterStore(
            root = root,
            maxTotalBytes = budget,
            maxChapterBytes = budget,
            maxChapters = 10,
            directoryMover = { sourceDirectory, destinationDirectory ->
                moveCalls++
                if (moveCalls == 2) throw IOException("Simulated second staging move failure")
                Files.move(
                    sourceDirectory.toPath(),
                    destinationDirectory.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                )
                Unit
            },
        )
        val incomingIdInStore = bounded.chapterId(incomingPage.sourceId, incomingPage.chapterUrl, scope)
        val failure = runCatching {
            bounded.registerChapter(
                pages = listOf(incomingPage),
                sourceScope = scope,
                workUrl = "https://library.example/work/Eviction Incoming",
                workTitle = "Eviction Incoming",
                chapterTitle = "Chapter 1",
                chapterOrdinal = 0,
            )
        }.exceptionOrNull()

        assertTrue(failure is IOException)
        assertEquals(3, moveCalls)
        assertTrue(File(root, firstId).isDirectory)
        assertTrue(File(root, secondId).isDirectory)
        assertArrayEquals(jpegOne, bounded.readPage(pageA, 1, scope)?.bytes)
        assertArrayEquals(jpegTwo, bounded.readPage(pageB, 1, scope)?.bytes)
        assertNull(bounded.readOfflinePage(incomingIdInStore, 0))
        assertFalse(File(root, incomingIdInStore).exists())
        assertTrue(root.listFiles().orEmpty().none { it.name.startsWith(".eviction-txn-") })
        assertEquals(2, bounded.chapterCount())
    }

    @Test
    fun uncommittedEvictionTransactionIsRolledBackWhenStoreReopens() {
        val root = directory.newFolder("eviction-recovery-root")
        val offline = ComicOfflineChapterStore(root)
        val chapterId = offline.registerChapter(
            pages = listOf(firstPage),
            sourceScope = scope,
            workUrl = "https://library.example/work/recovery",
            workTitle = "Recovery Work",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )
        offline.putPage(firstPage, 1, scope, "image/jpeg", jpegOne)

        val transaction = File(root, ".eviction-txn-crash-simulation")
        assertTrue(transaction.mkdir())
        Files.move(
            File(root, chapterId).toPath(),
            File(transaction, chapterId).toPath(),
            StandardCopyOption.ATOMIC_MOVE,
        )

        val reopened = ComicOfflineChapterStore(root)
        assertFalse(transaction.exists())
        assertArrayEquals(jpegOne, reopened.readOfflinePage(chapterId, 0)?.bytes)
    }

    @Test
    fun committedEvictionTransactionIsCleanedWhenStoreReopens() {
        val root = directory.newFolder("eviction-commit-recovery-root")
        val offline = ComicOfflineChapterStore(root)
        val chapterId = offline.registerChapter(
            pages = listOf(firstPage),
            sourceScope = scope,
            workUrl = "https://library.example/work/committed-recovery",
            workTitle = "Committed Recovery Work",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )
        offline.putPage(firstPage, 1, scope, "image/jpeg", jpegOne)

        val transaction = File(root, ".eviction-txn-committed-simulation")
        assertTrue(transaction.mkdir())
        Files.move(
            File(root, chapterId).toPath(),
            File(transaction, chapterId).toPath(),
            StandardCopyOption.ATOMIC_MOVE,
        )
        File(transaction, "COMMITTED").writeBytes(byteArrayOf(1))

        val reopened = ComicOfflineChapterStore(root)
        assertFalse(transaction.exists())
        assertTrue(reopened.listChapters().isEmpty())
    }

    @Test
    fun committedEvictionMarkerSurvivesCleanupFailureAndRetriesOnReopen() {
        val root = directory.newFolder("eviction-cleanup-retry-root")
        val offline = ComicOfflineChapterStore(root)
        val chapterId = offline.registerChapter(
            pages = listOf(firstPage),
            sourceScope = scope,
            workUrl = "https://library.example/work/cleanup-retry",
            workTitle = "Cleanup Retry Work",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )
        offline.putPage(firstPage, 1, scope, "image/jpeg", jpegOne)

        val transaction = File(root, ".eviction-txn-cleanup-retry")
        assertTrue(transaction.mkdir())
        Files.move(
            File(root, chapterId).toPath(),
            File(transaction, chapterId).toPath(),
            StandardCopyOption.ATOMIC_MOVE,
        )
        val marker = File(transaction, "COMMITTED")
        marker.writeBytes(byteArrayOf(1))

        var deleteCalls = 0
        val failure = runCatching {
            ComicOfflineChapterStore(
                root = root,
                directoryDeleter = { stagedDirectory ->
                    deleteCalls++
                    if (deleteCalls == 1) false else stagedDirectory.deleteRecursively()
                },
            )
        }.exceptionOrNull()

        assertTrue(failure is IllegalStateException)
        assertTrue(marker.isFile)
        assertTrue(File(transaction, chapterId).isDirectory)

        val reopened = ComicOfflineChapterStore(root)
        assertFalse(transaction.exists())
        assertTrue(reopened.listChapters().isEmpty())
    }

    @Test
    fun evictionSynchronizesDirectoryEntriesBeforeCommitAndCleanup() {
        val root = directory.newFolder("eviction-directory-sync-root")
        val source = ComicOfflineChapterStore(root)
        val firstId = source.registerChapter(
            pages = listOf(firstPage),
            sourceScope = scope,
            workUrl = "https://library.example/work/sync-first",
            workTitle = "Sync First",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )
        source.putPage(firstPage, 1, scope, "image/jpeg", jpegOne)

        val incomingPage = firstPage.copy(
            sourceId = "custom-css:sync-incoming",
            chapterUrl = "https://library.example/chapter/sync-incoming",
            url = "https://cdn.example/sync-incoming.jpg",
        )
        val events = mutableListOf<File>()
        val bounded = ComicOfflineChapterStore(
            root = root,
            maxTotalBytes = 1024 * 1024,
            maxChapterBytes = 512 * 1024,
            maxChapters = 1,
            directorySyncer = { events += it },
        )
        val incomingId = bounded.registerChapter(
            pages = listOf(incomingPage),
            sourceScope = scope,
            workUrl = "https://library.example/work/sync-incoming",
            workTitle = "Sync Incoming",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )

        assertEquals(root, events[0])
        assertEquals(root, events[1])
        val transaction = events[2]
        assertTrue(transaction.name.startsWith(".eviction-txn-"))
        assertTrue(events.subList(2, 7).all { it == transaction })
        assertEquals(root, events[7])
        assertEquals(root, events[8])
        assertEquals(File(root, incomingId), events[9])
        assertEquals(10, events.size)
        assertFalse(File(root, firstId).exists())
        assertEquals(1, bounded.chapterCount())
        assertTrue(root.listFiles().orEmpty().none { it.name.startsWith(".eviction-txn-") })
    }

    @Test
    fun directorySyncFailureBeforeCommitRollsBackStagedVictim() {
        val root = directory.newFolder("eviction-directory-sync-failure-root")
        val source = ComicOfflineChapterStore(root)
        val firstId = source.registerChapter(
            pages = listOf(firstPage),
            sourceScope = scope,
            workUrl = "https://library.example/work/sync-failure-first",
            workTitle = "Sync Failure First",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )
        source.putPage(firstPage, 1, scope, "image/jpeg", jpegOne)

        val incomingPage = firstPage.copy(
            sourceId = "custom-css:sync-failure-incoming",
            chapterUrl = "https://library.example/chapter/sync-failure-incoming",
            url = "https://cdn.example/sync-failure-incoming.jpg",
        )
        var transactionSyncFailures = 0
        val bounded = ComicOfflineChapterStore(
            root = root,
            maxTotalBytes = 1024 * 1024,
            maxChapterBytes = 512 * 1024,
            maxChapters = 1,
            directorySyncer = { directoryToSync ->
                if (directoryToSync.name.startsWith(".eviction-txn-") && transactionSyncFailures++ == 0) {
                    throw IOException("Simulated transaction directory fsync failure")
                }
            },
        )
        val incomingId = bounded.chapterId(incomingPage.sourceId, incomingPage.chapterUrl, scope)
        val failure = runCatching {
            bounded.registerChapter(
                pages = listOf(incomingPage),
                sourceScope = scope,
                workUrl = "https://library.example/work/sync-failure-incoming",
                workTitle = "Sync Failure Incoming",
                chapterTitle = "Chapter 1",
                chapterOrdinal = 0,
            )
        }.exceptionOrNull()

        assertTrue(failure is IOException)
        assertTrue(File(root, firstId).isDirectory)
        assertArrayEquals(jpegOne, bounded.readOfflinePage(firstId, 0)?.bytes)
        assertFalse(File(root, incomingId).exists())
        assertEquals(1, bounded.chapterCount())
        assertTrue(root.listFiles().orEmpty().none { it.name.startsWith(".eviction-txn-") })
    }

    @Test
    fun chapterDirectoryCreationAndDeletionSynchronizeParentEntries() {
        val root = File(directory.root, "new-offline-root")
        val events = mutableListOf<File>()
        val offline = ComicOfflineChapterStore(root, directorySyncer = { events += it })

        val chapterId = offline.registerChapter(
            pages = listOf(firstPage),
            sourceScope = scope,
            workUrl = "https://library.example/work/directory-lifecycle",
            workTitle = "Directory Lifecycle",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )

        assertEquals(directory.root, events[0])
        assertEquals(root, events[1])
        assertEquals(root, events[2])
        assertEquals(File(root, chapterId), events[3])

        events.clear()
        assertTrue(offline.deleteOfflineChapter(chapterId))
        assertEquals(listOf(root), events)
    }

    @Test
    fun emptyInterruptedEvictionTransactionIsRemovedWithoutChangingChapters() {
        val root = directory.newFolder("eviction-empty-crash-root")
        val offline = ComicOfflineChapterStore(root)
        val chapterId = offline.registerChapter(
            pages = listOf(firstPage),
            sourceScope = scope,
            workUrl = "https://library.example/work/empty-crash",
            workTitle = "Empty Crash",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )
        offline.putPage(firstPage, 1, scope, "image/jpeg", jpegOne)

        val transaction = File(root, ".eviction-txn-empty-crash")
        assertTrue(transaction.mkdir())
        File(transaction, "offline-interrupted.tmp").writeBytes(byteArrayOf(1, 2, 3))
        assertTrue(File(transaction, "offline-interrupted.tmp").isFile)

        val reopened = ComicOfflineChapterStore(root)

        assertFalse(transaction.exists())
        assertEquals(1, reopened.chapterCount())
        assertArrayEquals(jpegOne, reopened.readOfflinePage(chapterId, 0)?.bytes)
    }

    @Test
    fun partiallyStagedUncommittedTransactionRestoresOnlyMovedChapters() {
        val root = directory.newFolder("eviction-partial-crash-root")
        val offline = ComicOfflineChapterStore(root)
        val pageA = firstPage.copy(
            sourceId = "custom-css:partial-crash-a",
            chapterUrl = "https://library.example/chapter/partial-crash-a",
            url = "https://cdn.example/partial-crash-a.jpg",
        )
        val pageB = firstPage.copy(
            sourceId = "custom-css:partial-crash-b",
            chapterUrl = "https://library.example/chapter/partial-crash-b",
            url = "https://cdn.example/partial-crash-b.jpg",
        )
        val idA = offline.registerChapter(
            pages = listOf(pageA),
            sourceScope = scope,
            workUrl = "https://library.example/work/partial-crash-a",
            workTitle = "Partial Crash A",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )
        offline.putPage(pageA, 1, scope, "image/jpeg", jpegOne)
        val idB = offline.registerChapter(
            pages = listOf(pageB),
            sourceScope = scope,
            workUrl = "https://library.example/work/partial-crash-b",
            workTitle = "Partial Crash B",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )
        offline.putPage(pageB, 1, scope, "image/jpeg", jpegTwo)

        val transaction = File(root, ".eviction-txn-partial-crash")
        assertTrue(transaction.mkdir())
        Files.move(
            File(root, idA).toPath(),
            File(transaction, idA).toPath(),
            StandardCopyOption.ATOMIC_MOVE,
        )
        File(transaction, "offline-marker.tmp").writeBytes(byteArrayOf(9))
        assertTrue(File(transaction, "offline-marker.tmp").isFile)

        val reopened = ComicOfflineChapterStore(root)

        assertFalse(transaction.exists())
        assertTrue(File(root, idA).isDirectory)
        assertTrue(File(root, idB).isDirectory)
        assertArrayEquals(jpegOne, reopened.readOfflinePage(idA, 0)?.bytes)
        assertArrayEquals(jpegTwo, reopened.readOfflinePage(idB, 0)?.bytes)
        assertEquals(2, reopened.chapterCount())
    }

    @Test
    fun committedTransactionWithPartiallyDeletedVictimsFinishesCleanupOnReopen() {
        val root = directory.newFolder("eviction-partial-commit-root")
        val offline = ComicOfflineChapterStore(root)
        val pageA = firstPage.copy(
            sourceId = "custom-css:partial-commit-a",
            chapterUrl = "https://library.example/chapter/partial-commit-a",
            url = "https://cdn.example/partial-commit-a.jpg",
        )
        val pageB = firstPage.copy(
            sourceId = "custom-css:partial-commit-b",
            chapterUrl = "https://library.example/chapter/partial-commit-b",
            url = "https://cdn.example/partial-commit-b.jpg",
        )
        val idA = offline.registerChapter(
            pages = listOf(pageA),
            sourceScope = scope,
            workUrl = "https://library.example/work/partial-commit-a",
            workTitle = "Partial Commit A",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )
        offline.putPage(pageA, 1, scope, "image/jpeg", jpegOne)
        val idB = offline.registerChapter(
            pages = listOf(pageB),
            sourceScope = scope,
            workUrl = "https://library.example/work/partial-commit-b",
            workTitle = "Partial Commit B",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )
        offline.putPage(pageB, 1, scope, "image/jpeg", jpegTwo)

        val transaction = File(root, ".eviction-txn-partial-commit")
        assertTrue(transaction.mkdir())
        Files.move(
            File(root, idA).toPath(),
            File(transaction, idA).toPath(),
            StandardCopyOption.ATOMIC_MOVE,
        )
        Files.move(
            File(root, idB).toPath(),
            File(transaction, idB).toPath(),
            StandardCopyOption.ATOMIC_MOVE,
        )
        assertTrue(File(transaction, idA).deleteRecursively())
        File(transaction, "offline-cleanup.tmp").writeBytes(byteArrayOf(7))
        assertTrue(File(transaction, "offline-cleanup.tmp").isFile)
        File(transaction, "COMMITTED").writeBytes(byteArrayOf(1))
        assertTrue(File(transaction, "COMMITTED").isFile)

        val reopened = ComicOfflineChapterStore(root)

        assertFalse(transaction.exists())
        assertTrue(reopened.listChapters().isEmpty())
        assertEquals(0, reopened.chapterCount())
    }

    @Test
    fun visibleCommitMarkerSurvivesDirectorySyncFailureAndRecoveryCompletesEviction() {
        val root = directory.newFolder("eviction-commit-sync-failure-root")
        val original = ComicOfflineChapterStore(root)
        val originalId = original.registerChapter(
            pages = listOf(firstPage),
            sourceScope = scope,
            workUrl = "https://library.example/work/commit-sync-original",
            workTitle = "Commit Sync Original",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )
        original.putPage(firstPage, 1, scope, "image/jpeg", jpegOne)

        val incomingPage = firstPage.copy(
            sourceId = "custom-css:commit-sync-incoming",
            chapterUrl = "https://library.example/chapter/commit-sync-incoming",
            url = "https://cdn.example/commit-sync-incoming.jpg",
        )
        val failing = ComicOfflineChapterStore(
            root = root,
            maxTotalBytes = 1024 * 1024,
            maxChapterBytes = 512 * 1024,
            maxChapters = 1,
            directorySyncer = { directoryToSync ->
                if (
                    directoryToSync.name.startsWith(".eviction-txn-") &&
                    File(directoryToSync, "COMMITTED").isFile
                ) {
                    throw IOException("Simulated commit-marker directory fsync failure")
                }
            },
        )
        val incomingId = failing.chapterId(incomingPage.sourceId, incomingPage.chapterUrl, scope)
        val failure = runCatching {
            failing.registerChapter(
                pages = listOf(incomingPage),
                sourceScope = scope,
                workUrl = "https://library.example/work/commit-sync-incoming",
                workTitle = "Commit Sync Incoming",
                chapterTitle = "Chapter 1",
                chapterOrdinal = 0,
            )
        }.exceptionOrNull()

        assertTrue(failure is IOException)
        val transaction = root.listFiles().orEmpty().single {
            it.isDirectory && it.name.startsWith(".eviction-txn-")
        }
        assertTrue(File(transaction, "COMMITTED").isFile)
        assertTrue(File(transaction, originalId).isDirectory)
        assertFalse(File(root, originalId).exists())
        assertFalse(File(root, incomingId).exists())

        val reopened = ComicOfflineChapterStore(root)

        assertFalse(transaction.exists())
        assertEquals(0, reopened.chapterCount())
        assertTrue(reopened.listChapters().isEmpty())
    }

    @Test
    fun recoveryCanBeRetriedAfterDirectorySyncFailsMidRollback() {
        val root = directory.newFolder("eviction-recovery-retry-root")
        val offline = ComicOfflineChapterStore(root)
        val pageA = firstPage.copy(
            sourceId = "custom-css:recovery-retry-a",
            chapterUrl = "https://library.example/chapter/recovery-retry-a",
            url = "https://cdn.example/recovery-retry-a.jpg",
        )
        val pageB = firstPage.copy(
            sourceId = "custom-css:recovery-retry-b",
            chapterUrl = "https://library.example/chapter/recovery-retry-b",
            url = "https://cdn.example/recovery-retry-b.jpg",
        )
        val idA = offline.registerChapter(
            pages = listOf(pageA),
            sourceScope = scope,
            workUrl = "https://library.example/work/recovery-retry-a",
            workTitle = "Recovery Retry A",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )
        offline.putPage(pageA, 1, scope, "image/jpeg", jpegOne)
        val idB = offline.registerChapter(
            pages = listOf(pageB),
            sourceScope = scope,
            workUrl = "https://library.example/work/recovery-retry-b",
            workTitle = "Recovery Retry B",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )
        offline.putPage(pageB, 1, scope, "image/jpeg", jpegTwo)

        val transaction = File(root, ".eviction-txn-recovery-retry")
        assertTrue(transaction.mkdir())
        Files.move(
            File(root, idA).toPath(),
            File(transaction, idA).toPath(),
            StandardCopyOption.ATOMIC_MOVE,
        )
        Files.move(
            File(root, idB).toPath(),
            File(transaction, idB).toPath(),
            StandardCopyOption.ATOMIC_MOVE,
        )

        var rootSyncFailures = 0
        val failure = runCatching {
            ComicOfflineChapterStore(
                root = root,
                directorySyncer = { directoryToSync ->
                    if (directoryToSync == root && rootSyncFailures++ == 0) {
                        throw IOException("Simulated recovery directory fsync failure")
                    }
                },
            )
        }.exceptionOrNull()

        assertTrue(failure is IOException)
        assertTrue(File(root, idA).isDirectory xor File(root, idB).isDirectory)
        assertTrue(transaction.isDirectory)
        val reopened = ComicOfflineChapterStore(root)

        assertFalse(transaction.exists())
        assertArrayEquals(jpegOne, reopened.readOfflinePage(idA, 0)?.bytes)
        assertArrayEquals(jpegTwo, reopened.readOfflinePage(idB, 0)?.bytes)
        assertEquals(2, reopened.chapterCount())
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
    fun cancellableAuditReportsChapterProgressAndResumesAfterCancellation() = runBlocking {
        val offline = store()
        val firstPages = listOf(firstPage)
        val secondPages = listOf(firstPage.copy(
            chapterUrl = "https://library.example/chapter/2",
            url = "https://cdn.example/chapter-2.jpg",
        ))
        val firstId = offline.registerChapter(
            pages = firstPages,
            sourceScope = scope,
            workUrl = "https://library.example/work/cancellable",
            workTitle = "Cancellable Audit",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )
        val secondId = offline.registerChapter(
            pages = secondPages,
            sourceScope = scope,
            workUrl = "https://library.example/work/cancellable",
            workTitle = "Cancellable Audit",
            chapterTitle = "Chapter 2",
            chapterOrdinal = 1,
        )
        offline.putPage(firstPages.single(), 1, scope, "image/jpeg", jpegOne)
        offline.putPage(secondPages.single(), 1, scope, "image/jpeg", jpegTwo)

        fun corrupt(chapterId: String): File {
            val payload = File(directory.root, chapterId).listFiles().orEmpty()
                .single { it.isFile && it.extension == "jpg" }
            payload.writeBytes(payload.readBytes() + byteArrayOf(9))
            return payload
        }
        val firstPayload = corrupt(firstId)
        val secondPayload = corrupt(secondId)
        val firstAuditId = listOf(firstId, secondId).sorted().first()
        val firstAuditPayload = if (firstAuditId == firstId) firstPayload else secondPayload
        val secondAuditPayload = if (firstAuditId == firstId) secondPayload else firstPayload

        val progress = mutableListOf<ComicOfflineAuditProgress>()
        val cancelled = runCatching {
            offline.auditAndRepairCancellable { update ->
                progress += update
                if (update.processedChapters == 1) {
                    throw CancellationException("cancel after first chapter")
                }
            }
        }.exceptionOrNull()

        assertTrue(cancelled is CancellationException)
        assertEquals(listOf(0, 1), progress.map(ComicOfflineAuditProgress::processedChapters))
        assertEquals(2, progress.last().totalChapters)
        assertFalse(firstAuditPayload.exists())
        assertTrue(secondAuditPayload.exists())

        val resumedProgress = mutableListOf<ComicOfflineAuditProgress>()
        val report = offline.auditAndRepairCancellable { resumedProgress += it }
        assertEquals(2, report.chaptersScanned)
        assertEquals(0, report.verifiedPages)
        assertEquals(1, report.removedCorruptPages)
        assertEquals(0, report.removedOrphanFiles)
        assertFalse(secondAuditPayload.exists())
        assertEquals(2, resumedProgress.last().processedChapters)
        assertEquals(2, resumedProgress.last().totalChapters)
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
        val chapterDirectory = File(directory.root, chapterId)
        val orphan = File(chapterDirectory, "abandoned-audit.tmp").apply {
            writeBytes(byteArrayOf(1, 2, 3))
        }

        val report = offline.auditAndRepair()
        val record = offline.listChapters().single()

        assertEquals(1, report.removedCorruptPages)
        assertEquals(1, report.removedOrphanFiles)
        assertEquals(1, report.verifiedPages)
        assertFalse(orphan.exists())
        assertEquals(1, record.downloadedPages)
        assertFalse(record.isComplete)
        assertNull(offline.readOfflinePage(chapterId, corruptedPage.index))
    }

    @Test
    fun auditRemovesSameLengthTamperedPageAndKeepsVerifiedChapterPage() {
        val pages = listOf(firstPage, secondPage)
        val offline = store()
        val chapterId = offline.registerChapter(
            pages = pages,
            sourceScope = scope,
            workUrl = "https://library.example/work/same-length-audit",
            workTitle = "Same Length Audit Work",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )
        offline.putPage(firstPage, pages.size, scope, "image/jpeg", jpegOne)
        offline.putPage(secondPage, pages.size, scope, "image/jpeg", jpegTwo)
        assertEquals(jpegOne.size, jpegTwo.size)

        // Preserve the byte count and JPEG signature while changing the first page digest.
        val corruptedFile = directory.root.walkTopDown().single {
            it.isFile && it.name.endsWith(".jpg") &&
                it.name.contains(ComicPageCacheKey.create(firstPage, scope))
        }
        corruptedFile.writeBytes(jpegTwo)

        val report = offline.auditAndRepair()
        val record = offline.listChapters().single()

        assertEquals(1, report.removedCorruptPages)
        assertEquals(1, report.verifiedPages)
        assertEquals(1, record.downloadedPages)
        assertFalse(record.isComplete)
        assertNull(offline.readOfflinePage(chapterId, firstPage.index))
        assertArrayEquals(jpegTwo, offline.readOfflinePage(chapterId, secondPage.index)?.bytes)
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

    @Test
    fun offlineLibraryDoesNotCountSameLengthTamperedPayloadAsDownloaded() {
        val pages = listOf(firstPage)
        val offline = store()
        offline.registerChapter(
            pages = pages,
            sourceScope = scope,
            workUrl = "https://library.example/work/tamper",
            workTitle = "Tamper Work",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )
        offline.putPage(firstPage, pages.size, scope, "image/jpeg", jpegOne)
        val stored = directory.root.walkTopDown().first { it.isFile && it.name.endsWith(".jpg") }
        assertEquals(jpegOne.size, jpegTwo.size)

        // Keep the byte count and JPEG signature valid while changing the committed digest.
        stored.writeBytes(jpegTwo)

        val record = offline.listChapters().single()
        assertEquals(0, record.downloadedPages)
        assertFalse(record.isComplete)
    }

    @Test
    fun offlineCatalogStreamsLargePayloadAcrossMultipleBuffers() {
        val largeJpeg = ByteArray(512 * 1024 + 37) { (it % 251).toByte() }.apply {
            this[0] = 0xff.toByte()
            this[1] = 0xd8.toByte()
            this[2] = 0xff.toByte()
        }
        val offline = store()
        val chapterId = offline.registerChapter(
            pages = listOf(firstPage),
            sourceScope = scope,
            workUrl = "https://library.example/work/large-stream",
            workTitle = "Large Stream Work",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
        )
        offline.putPage(firstPage, 1, scope, "image/jpeg", largeJpeg)

        val record = offline.listChapters().single()
        val audit = offline.auditAndRepair()

        assertEquals(chapterId, record.id)
        assertEquals(1, record.downloadedPages)
        assertTrue(record.isComplete)
        assertEquals(largeJpeg.size.toLong(), record.totalBytes)
        assertEquals(1, audit.verifiedPages)
        assertEquals(0, audit.removedCorruptPages)
        assertArrayEquals(largeJpeg, offline.readOfflinePage(chapterId, 0)?.bytes)
    }

    @Test
    fun impossiblePinnedCapacityCheckDoesNotEvictUnrelatedOfflineChapters() {
        val root = directory.newFolder("capacity-root")
        val probeRoot = directory.newFolder("capacity-probe")
        val source = ComicOfflineChapterStore(root)

        val unrelatedPage = firstPage.copy(
            sourceId = "custom-css:unrelated",
            chapterUrl = "https://library.example/chapter/unrelated",
            url = "https://cdn.example/unrelated.jpg",
        )
        val pinnedPage = firstPage.copy(
            sourceId = "custom-css:pinned",
            chapterUrl = "https://library.example/chapter/pinned",
            url = "https://cdn.example/pinned.jpg",
        )
        val incomingPage = firstPage.copy(
            sourceId = "custom-css:incoming",
            chapterUrl = "https://library.example/chapter/incoming",
            url = "https://cdn.example/incoming.jpg",
        )
        val unrelatedBytes = byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 7, 8, 9)
        val pinnedBytes = byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 10, 11, 12)

        fun register(
            target: ComicOfflineChapterStore,
            page: ComicPage,
            workName: String,
            protectedChapterIds: Set<String> = emptySet(),
        ): String = target.registerChapter(
            pages = listOf(page),
            sourceScope = scope,
            workUrl = "https://library.example/work/$workName",
            workTitle = "Capacity Work",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 0,
            protectedChapterIds = protectedChapterIds,
        )

        val unrelatedId = register(source, unrelatedPage, "unrelated")
        source.putPage(unrelatedPage, 1, scope, "image/jpeg", unrelatedBytes)
        val pinnedId = register(source, pinnedPage, "pinned")
        source.putPage(pinnedPage, 1, scope, "image/jpeg", pinnedBytes)

        // Measure the exact incoming manifest footprint without changing the real store.
        val probe = ComicOfflineChapterStore(probeRoot)
        val incomingId = register(probe, incomingPage, "incoming")
        val pinnedDirectoryBytes = File(root, pinnedId).walkTopDown()
            .filter(File::isFile).sumOf(File::length)
        val incomingDirectoryBytes = File(probeRoot, incomingId).walkTopDown()
            .filter(File::isFile).sumOf(File::length)
        val impossibleBudget = pinnedDirectoryBytes + incomingDirectoryBytes - 1L
        assertTrue(impossibleBudget > pinnedDirectoryBytes)
        assertTrue(impossibleBudget >= incomingDirectoryBytes)

        val bounded = ComicOfflineChapterStore(
            root = root,
            maxTotalBytes = impossibleBudget,
            maxChapterBytes = impossibleBudget,
            maxChapters = 10,
        )
        val incomingIdFromRealStore = bounded.chapterId(
            incomingPage.sourceId,
            incomingPage.chapterUrl,
            scope,
        )
        val failure = runCatching {
            register(
                bounded,
                incomingPage,
                "incoming",
                protectedChapterIds = setOf(pinnedId, incomingIdFromRealStore),
            )
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
        assertTrue(File(root, unrelatedId).isDirectory)
        assertArrayEquals(unrelatedBytes, bounded.readPage(unrelatedPage, 1, scope)?.bytes)
        assertTrue(File(root, pinnedId).isDirectory)
        assertArrayEquals(pinnedBytes, bounded.readPage(pinnedPage, 1, scope)?.bytes)
        assertFalse(File(root, incomingIdFromRealStore).exists())
    }

}
