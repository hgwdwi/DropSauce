package org.koitharu.kotatsu.comic.source.cache

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.koitharu.kotatsu.comic.source.ComicPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ComicOfflineDownloadCoordinatorTest {

    @get:Rule
    val directory = TemporaryFolder()

    private val scope = "offline-coordinator-test"
    private val pages = listOf(
        ComicPage("custom-css:resume", "https://reader.example/chapter/1", "https://cdn.example/1.jpg", 0),
        ComicPage("custom-css:resume", "https://reader.example/chapter/1", "https://cdn.example/2.jpg", 1),
        ComicPage("custom-css:resume", "https://reader.example/chapter/1", "https://cdn.example/3.jpg", 2),
    )

    private fun bytes(index: Int) = byteArrayOf(
        0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), index.toByte(), 9, 7,
    )

    @Test
    fun skipsVerifiedPagesAndDownloadsOnlyMissingPages() = runBlocking {
        val store = ComicOfflineChapterStore(directory.root)
        store.putPage(pages[0], pages.size, scope, "image/jpeg", bytes(0))
        val fetched = mutableListOf<Int>()
        val coordinator = ComicOfflineDownloadCoordinator(store)

        val result = coordinator.downloadChapter(
            pages = pages,
            sourceScope = scope,
            ensurePage = { page ->
                fetched += page.index
                store.putPage(page, pages.size, scope, "image/jpeg", bytes(page.index))
            },
        )

        assertEquals(listOf(1, 2), fetched)
        assertEquals(3, result.downloadedPages)
        assertTrue(result.isComplete)
    }

    @Test
    fun cancellationLeavesCompletedPagesForTheNextAttempt() = runBlocking {
        val store = ComicOfflineChapterStore(directory.root)
        val firstAttempt = ComicOfflineDownloadCoordinator(store)
        val firstFetched = mutableListOf<Int>()

        val failure = runCatching {
            firstAttempt.downloadChapter(
                pages = pages,
                sourceScope = scope,
                ensurePage = { page ->
                    firstFetched += page.index
                    if (page.index == 1) throw CancellationException("simulated interruption")
                    store.putPage(page, pages.size, scope, "image/jpeg", bytes(page.index))
                },
            )
        }.exceptionOrNull()

        assertTrue(failure is CancellationException)
        assertEquals(listOf(0, 1), firstFetched)
        assertEquals(1, store.snapshot(pages, scope).downloadedPages)

        val resumedFetched = mutableListOf<Int>()
        val result = ComicOfflineDownloadCoordinator(ComicOfflineChapterStore(directory.root))
            .downloadChapter(pages, scope, ensurePage = { page ->
                resumedFetched += page.index
                store.putPage(page, pages.size, scope, "image/jpeg", bytes(page.index))
            })

        assertEquals(listOf(1, 2), resumedFetched)
        assertTrue(result.isComplete)
    }

    @Test
    fun callbackMustPersistAValidPageBeforeItCountsAsDownloaded() = runBlocking {
        val store = ComicOfflineChapterStore(directory.root)
        val failure = runCatching {
            ComicOfflineDownloadCoordinator(store).downloadChapter(
                pages = pages.take(1),
                sourceScope = scope,
                ensurePage = { },
            )
        }.exceptionOrNull()

        assertTrue(failure is IllegalStateException)
        assertEquals(0, store.snapshot(pages.take(1), scope).downloadedPages)
    }
}
