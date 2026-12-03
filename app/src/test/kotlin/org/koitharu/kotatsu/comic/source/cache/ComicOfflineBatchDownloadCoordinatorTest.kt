package org.koitharu.kotatsu.comic.source.cache

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.koitharu.kotatsu.comic.source.ComicChapter
import org.koitharu.kotatsu.comic.source.ComicPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ComicOfflineBatchDownloadCoordinatorTest {

    @get:Rule
    val directory = TemporaryFolder()

    private val sourceScope = "offline-batch-test"
    private val workUrl = "https://reader.example/work/one"
    private val workTitle = "Batch Work"
    private val chapters = listOf(
        ComicChapter("custom-css:batch", workUrl, "Chapter 1", "https://reader.example/chapter/1", 0),
        ComicChapter("custom-css:batch", workUrl, "Chapter 2", "https://reader.example/chapter/2", 1),
        ComicChapter("custom-css:batch", workUrl, "Chapter 3", "https://reader.example/chapter/3", 2),
    )

    private fun pages(chapter: ComicChapter): List<ComicPage> = listOf(
        ComicPage(chapter.sourceId, chapter.url, "https://cdn.example/${chapter.ordinal}-1.jpg", 0),
        ComicPage(chapter.sourceId, chapter.url, "https://cdn.example/${chapter.ordinal}-2.jpg", 1),
    )

    private fun bytes(chapterOrdinal: Int, pageIndex: Int) = byteArrayOf(
        0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), chapterOrdinal.toByte(), pageIndex.toByte(), 7,
    )

    private fun coordinator(store: ComicOfflineChapterStore) =
        ComicOfflineBatchDownloadCoordinator(store)

    @Test
    fun downloadsSelectedChaptersInOrdinalOrderAndIndexesThemOffline() = runBlocking {
        val store = ComicOfflineChapterStore(directory.root)
        val loadOrder = mutableListOf<Int>()
        val fetchOrder = mutableListOf<Pair<Int, Int>>()
        val progress = mutableListOf<ComicOfflineBatchDownloadProgress>()

        val result = coordinator(store).downloadChapters(
            chapters = listOf(chapters[2], chapters[0], chapters[1]),
            workTitle = workTitle,
            sourceScope = sourceScope,
            loadPages = { chapter ->
                loadOrder += chapter.ordinal
                pages(chapter)
            },
            ensurePage = { page, pageCount, protectedChapterIds ->
                val ordinal = chapters.single { it.url == page.chapterUrl }.ordinal
                fetchOrder += ordinal to page.index
                store.putPage(
                    page, pageCount, sourceScope, "image/jpeg", bytes(ordinal, page.index),
                    protectedChapterIds = protectedChapterIds,
                )
            },
            onProgress = { progress.add(it) },
        )

        assertEquals(listOf(0, 1, 2), loadOrder)
        assertEquals(
            listOf(0 to 0, 0 to 1, 1 to 0, 1 to 1, 2 to 0, 2 to 1),
            fetchOrder,
        )
        assertEquals(3, result.completedChapters)
        assertEquals(3, result.totalChapters)
        assertEquals(6, result.downloadedPages)
        assertEquals(6, result.totalPages)
        assertTrue(result.isComplete)
        assertTrue(result.failures.isEmpty())
        assertEquals(listOf(0, 1, 2), store.listChapters().map { it.chapterOrdinal }.sorted())
        assertTrue(progress.last().currentChapterTitle == null)
        assertEquals(3, progress.last().completedChapters)
    }

    @Test
    fun failedChapterDoesNotBlockLaterChaptersAndRetainsPartialPages() = runBlocking {
        val store = ComicOfflineChapterStore(directory.root)
        val result = coordinator(store).downloadChapters(
            chapters = chapters.take(2),
            workTitle = workTitle,
            sourceScope = sourceScope,
            loadPages = ::pages,
            ensurePage = { page, pageCount, protectedChapterIds ->
                val ordinal = chapters.single { it.url == page.chapterUrl }.ordinal
                if (ordinal == 0 && page.index == 1) {
                    throw IllegalStateException("simulated source failure after one persisted page")
                }
                store.putPage(
                    page, pageCount, sourceScope, "image/jpeg", bytes(ordinal, page.index),
                    protectedChapterIds = protectedChapterIds,
                )
            },
        )

        assertEquals(1, result.completedChapters)
        assertEquals(2, result.totalChapters)
        assertEquals(1, result.failures.size)
        assertEquals("Chapter 1", result.failures.single().chapterTitle)
        assertEquals("IllegalStateException", result.failures.single().failureType)
        assertEquals(3, result.downloadedPages)
        assertEquals(4, result.totalPages)
        assertFalse(result.isComplete)
        assertEquals(1, store.listChapters().single { it.chapterOrdinal == 0 }.downloadedPages)
        assertEquals(2, store.listChapters().single { it.chapterOrdinal == 1 }.downloadedPages)
    }

    @Test
    fun cancellationStopsTheQueueAndASecondAttemptResumesVerifiedPages() = runBlocking {
        val store = ComicOfflineChapterStore(directory.root)
        val firstAttempt = runCatching {
            coordinator(store).downloadChapters(
                chapters = chapters.take(2),
                workTitle = workTitle,
                sourceScope = sourceScope,
                loadPages = ::pages,
                ensurePage = { page, pageCount, protectedChapterIds ->
                    val ordinal = chapters.single { it.url == page.chapterUrl }.ordinal
                    if (ordinal == 1 && page.index == 0) {
                        throw CancellationException("simulated interruption")
                    }
                    store.putPage(
                        page, pageCount, sourceScope, "image/jpeg", bytes(ordinal, page.index),
                        protectedChapterIds = protectedChapterIds,
                    )
                },
            )
        }.exceptionOrNull()

        assertTrue(firstAttempt is CancellationException)
        val firstChapterPages = pages(chapters[0])
        val secondChapterPages = pages(chapters[1])
        assertTrue(store.snapshot(firstChapterPages, sourceScope).isComplete)
        assertEquals(0, store.snapshot(secondChapterPages, sourceScope).downloadedPages)

        val resumed = mutableListOf<Pair<Int, Int>>()
        val result = coordinator(store).downloadChapters(
            chapters = chapters.take(2),
            workTitle = workTitle,
            sourceScope = sourceScope,
            loadPages = ::pages,
            ensurePage = { page, pageCount, protectedChapterIds ->
                val ordinal = chapters.single { it.url == page.chapterUrl }.ordinal
                resumed += ordinal to page.index
                store.putPage(
                    page, pageCount, sourceScope, "image/jpeg", bytes(ordinal, page.index),
                    protectedChapterIds = protectedChapterIds,
                )
            },
        )

        assertEquals(listOf(1 to 0, 1 to 1), resumed)
        assertTrue(result.isComplete)
        assertEquals(4, result.downloadedPages)
    }

    @Test
    fun sourceConfigurationChangeDuringChapterLoadingAbortsWholeQueue() = runBlocking {
        val store = ComicOfflineChapterStore(directory.root)
        val loadedOrdinals = mutableListOf<Int>()

        val failure = runCatching {
            coordinator(store).downloadChapters(
                chapters = chapters.take(2),
                workTitle = workTitle,
                sourceScope = sourceScope,
                loadPages = { chapter ->
                    loadedOrdinals += chapter.ordinal
                    if (chapter.ordinal == 0) throw ComicOfflineBatchSourceChangedException()
                    pages(chapter)
                },
                ensurePage = { _, _, _ -> error("must not be called") },
            )
        }.exceptionOrNull()

        assertTrue(failure is ComicOfflineBatchSourceChangedException)
        assertEquals(listOf(0), loadedOrdinals)
        assertTrue(store.listChapters().isEmpty())
    }

    @Test
    fun sourceConfigurationChangeDuringPageTransferAbortsWholeQueue() = runBlocking {
        val store = ComicOfflineChapterStore(directory.root)
        val loadedOrdinals = mutableListOf<Int>()

        val failure = runCatching {
            coordinator(store).downloadChapters(
                chapters = chapters.take(2),
                workTitle = workTitle,
                sourceScope = sourceScope,
                loadPages = { chapter ->
                    loadedOrdinals += chapter.ordinal
                    pages(chapter)
                },
                ensurePage = { _, _, _ -> throw ComicOfflineBatchSourceChangedException() },
            )
        }.exceptionOrNull()

        assertTrue(failure is ComicOfflineBatchSourceChangedException)
        assertEquals(listOf(0), loadedOrdinals)
    }

    @Test
    fun sourceConfigurationChangeKeepsVerifiedPagesAndStopsLaterChapters() = runBlocking {
        val store = ComicOfflineChapterStore(directory.root)
        val loadedOrdinals = mutableListOf<Int>()

        val failure = runCatching {
            coordinator(store).downloadChapters(
                chapters = chapters.take(2),
                workTitle = workTitle,
                sourceScope = sourceScope,
                loadPages = { chapter ->
                    loadedOrdinals += chapter.ordinal
                    pages(chapter)
                },
                ensurePage = { page, pageCount, protectedChapterIds ->
                    if (page.index == 1) {
                        throw ComicOfflineBatchSourceChangedException()
                    }
                    store.putPage(
                        page,
                        pageCount,
                        sourceScope,
                        "image/jpeg",
                        bytes(0, page.index),
                        protectedChapterIds = protectedChapterIds,
                    )
                },
            )
        }.exceptionOrNull()

        assertTrue(failure is ComicOfflineBatchSourceChangedException)
        assertEquals(listOf(0), loadedOrdinals)
        assertEquals(1, store.snapshot(pages(chapters[0]), sourceScope).downloadedPages)
        assertEquals(0, store.snapshot(pages(chapters[1]), sourceScope).downloadedPages)
    }

    @Test
    fun rejectsMoreThanOneHundredChaptersBeforeLoadingAnyPages() = runBlocking {
        val store = ComicOfflineChapterStore(directory.root)
        val oversized = List(101) { ordinal ->
            ComicChapter(
                sourceId = chapters.first().sourceId,
                workUrl = workUrl,
                title = "Chapter ${ordinal + 1}",
                url = "https://reader.example/chapter/${ordinal + 1}",
                ordinal = ordinal,
            )
        }
        var loadCount = 0
        val failure = runCatching {
            coordinator(store).downloadChapters(
                chapters = oversized,
                workTitle = workTitle,
                sourceScope = sourceScope,
                loadPages = { chapter -> loadCount++; pages(chapter) },
                ensurePage = { _, _, _ -> error("must not be called") },
            )
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
        assertEquals(0, loadCount)
        assertTrue(store.listChapters().isEmpty())
    }

    @Test
    fun malformedPageListIsRejectedBeforeChapterRegistration() = runBlocking {
        val store = ComicOfflineChapterStore(directory.root)
        val result = coordinator(store).downloadChapters(
            chapters = chapters.take(1),
            workTitle = workTitle,
            sourceScope = sourceScope,
            loadPages = { chapter ->
                pages(chapter).map { it.copy(chapterUrl = "https://reader.example/other") }
            },
            ensurePage = { _, _, _ -> error("must not be called") },
        )

        assertEquals(0, result.completedChapters)
        assertEquals(1, result.failures.size)
        assertEquals(0, result.totalPages)
        assertTrue(store.listChapters().isEmpty())
    }

    @Test
    fun batchPinsEarlierChaptersInsteadOfEvictingThemWhenStoreBudgetIsFull() = runBlocking {
        val store = ComicOfflineChapterStore(directory.root, maxChapters = 1)
        val result = coordinator(store).downloadChapters(
            chapters = chapters.take(2),
            workTitle = workTitle,
            sourceScope = sourceScope,
            loadPages = ::pages,
            ensurePage = { page, pageCount, protectedChapterIds ->
                val ordinal = chapters.single { it.url == page.chapterUrl }.ordinal
                store.putPage(
                    page,
                    pageCount,
                    sourceScope,
                    "image/jpeg",
                    bytes(ordinal, page.index),
                    protectedChapterIds = protectedChapterIds,
                )
            },
        )

        assertEquals(1, result.completedChapters)
        assertEquals(1, result.failures.size)
        val retained = store.listChapters().single()
        assertEquals(0, retained.chapterOrdinal)
        assertTrue(retained.isComplete)
        assertEquals(1, store.chapterCount())
    }

    @Test
    fun rejectsMixedWorksBeforeLoadingAnyPages() = runBlocking {
        val store = ComicOfflineChapterStore(directory.root)
        var loadCount = 0
        val otherWork = chapters[1].copy(workUrl = "https://reader.example/work/two")
        val failure = runCatching {
            coordinator(store).downloadChapters(
                chapters = listOf(chapters[0], otherWork),
                workTitle = workTitle,
                sourceScope = sourceScope,
                loadPages = { chapter -> loadCount++; pages(chapter) },
                ensurePage = { _, _, _ -> error("must not be called") },
            )
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
        assertEquals(0, loadCount)
        assertTrue(store.listChapters().isEmpty())
    }
}
