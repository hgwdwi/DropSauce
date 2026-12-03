package org.koitharu.kotatsu.comic.source.cache

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koitharu.kotatsu.comic.source.ComicPage
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive

internal data class ComicOfflineDownloadProgress(
    val downloadedPages: Int,
    val totalPages: Int,
    val downloadedBytes: Long,
)

internal class ComicOfflineDownloadCoordinator(
    private val store: ComicOfflineChapterStore,
) {
    /**
     * ensurePage must fetch and persist one validated page into [store].
     * Completed pages are verified before being skipped; cancellation leaves them intact.
     */
    suspend fun downloadChapter(
        pages: List<ComicPage>,
        sourceScope: String,
        ensurePage: suspend (ComicPage) -> Unit,
        onProgress: suspend (ComicOfflineDownloadProgress) -> Unit = {},
    ): ComicOfflineChapterSnapshot {
        require(pages.isNotEmpty() && pages.size <= MAX_PAGES)
        require(pages.withIndex().all { (index, page) ->
            page.index == index && page.sourceId == pages.first().sourceId &&
                page.chapterUrl == pages.first().chapterUrl
        })

        var snapshot = withContext(Dispatchers.IO) { store.snapshot(pages, sourceScope) }
        var completed = snapshot.downloadedPages
        var bytes = snapshot.totalBytes
        onProgress(ComicOfflineDownloadProgress(completed, pages.size, bytes))

        for (page in pages) {
            coroutineContext.ensureActive()
            val cached = withContext(Dispatchers.IO) {
                store.readPage(page, pages.size, sourceScope)
            }
            if (cached == null) {
                ensurePage(page)
                val persisted = withContext(Dispatchers.IO) {
                    store.readPage(page, pages.size, sourceScope)
                } ?: error("Downloaded comic page did not pass offline integrity verification")
                completed++
                bytes += persisted.bytes.size
                onProgress(ComicOfflineDownloadProgress(completed, pages.size, bytes))
            }
        }

        snapshot = withContext(Dispatchers.IO) { store.snapshot(pages, sourceScope) }
        check(snapshot.isComplete) { "Comic chapter download is incomplete" }
        onProgress(ComicOfflineDownloadProgress(snapshot.downloadedPages, pages.size, snapshot.totalBytes))
        return snapshot
    }

    private companion object {
        const val MAX_PAGES = 10_000
    }
}
