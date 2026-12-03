package org.koitharu.kotatsu.comic.source.cache

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.koitharu.kotatsu.comic.source.ComicChapter
import org.koitharu.kotatsu.comic.source.ComicPage
import kotlin.coroutines.coroutineContext

/**
 * Aggregate progress for a sequential, resumable multi-chapter download.
 *
 * Page bytes are committed by [ComicOfflineDownloadCoordinator] before they contribute to
 * progress. A failed chapter does not discard completed pages or block later chapters.
 */
internal data class ComicOfflineBatchDownloadProgress(
    val completedChapters: Int,
    val totalChapters: Int,
    val currentChapterTitle: String?,
    val downloadedPages: Int,
    val totalPages: Int,
    val downloadedBytes: Long,
    val failedChapters: Int,
)

internal data class ComicOfflineBatchChapterFailure(
    val chapterTitle: String,
    val failureType: String,
)

internal data class ComicOfflineBatchDownloadResult(
    val completedChapters: Int,
    val totalChapters: Int,
    val downloadedPages: Int,
    val totalPages: Int,
    val downloadedBytes: Long,
    val failures: List<ComicOfflineBatchChapterFailure>,
) {
    val isComplete: Boolean
        get() = completedChapters == totalChapters && failures.isEmpty()
}

/**
 * Downloads a bounded selection of chapters from one work in stable chapter order.
 *
 * Page lists are loaded just-in-time for each chapter so source adapters that retain a bounded
 * page-reference cache are not invalidated by preloading an entire work. Each chapter is indexed
 * before transfer; cancellation therefore leaves its verified pages available for a later resume.
 */
internal class ComicOfflineBatchDownloadCoordinator(
    private val store: ComicOfflineChapterStore,
) {
    private val chapterCoordinator = ComicOfflineDownloadCoordinator(store)

    suspend fun downloadChapters(
        chapters: List<ComicChapter>,
        workTitle: String,
        sourceScope: String,
        loadPages: suspend (ComicChapter) -> List<ComicPage>,
        ensurePage: suspend (ComicPage, Int, Set<String>) -> Unit,
        onProgress: suspend (ComicOfflineBatchDownloadProgress) -> Unit = {},
    ): ComicOfflineBatchDownloadResult {
        validateQueue(chapters, workTitle, sourceScope)
        val protectedChapterIds = chapters.mapTo(LinkedHashSet<String>()) { chapter ->
            store.chapterId(chapter.sourceId, chapter.url, sourceScope)
        }

        var completedChapters = 0
        var downloadedPages = 0
        var totalPages = 0
        var downloadedBytes = 0L
        val failures = ArrayList<ComicOfflineBatchChapterFailure>(chapters.size)

        suspend fun publish(currentTitle: String?) {
            onProgress(
                ComicOfflineBatchDownloadProgress(
                    completedChapters = completedChapters,
                    totalChapters = chapters.size,
                    currentChapterTitle = currentTitle,
                    downloadedPages = downloadedPages,
                    totalPages = totalPages,
                    downloadedBytes = downloadedBytes,
                    failedChapters = failures.size,
                ),
            )
        }

        publish(null)
        for (chapter in chapters.sortedBy(ComicChapter::ordinal)) {
            coroutineContext.ensureActive()
            var currentProgress: ComicOfflineDownloadProgress? = null
            publish(chapter.title)
            try {
                val pages = loadPages(chapter)
                validatePages(chapter, pages)
                require(totalPages + pages.size <= MAX_BATCH_PAGES) { "Batch page limit exceeded" }
                totalPages += pages.size

                withContext(Dispatchers.IO) {
                    store.registerChapter(
                        pages = pages,
                        sourceScope = sourceScope,
                        workUrl = chapter.workUrl,
                        workTitle = workTitle,
                        chapterTitle = chapter.title,
                        chapterOrdinal = chapter.ordinal,
                        protectedChapterIds = protectedChapterIds,
                    )
                }

                val snapshot = chapterCoordinator.downloadChapter(
                    pages = pages,
                    sourceScope = sourceScope,
                    ensurePage = { page -> ensurePage(page, pages.size, protectedChapterIds) },
                    onProgress = { progress ->
                        currentProgress = progress
                        onProgress(
                            ComicOfflineBatchDownloadProgress(
                                completedChapters = completedChapters,
                                totalChapters = chapters.size,
                                currentChapterTitle = chapter.title,
                                downloadedPages = downloadedPages + progress.downloadedPages,
                                totalPages = totalPages,
                                downloadedBytes = downloadedBytes + progress.downloadedBytes,
                                failedChapters = failures.size,
                            ),
                        )
                    },
                )
                downloadedPages += snapshot.downloadedPages
                downloadedBytes += snapshot.totalBytes
                completedChapters++
                publish(chapter.title)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: ComicOfflineBatchSourceChangedException) {
                // Source identity is part of the offline cache key. A changed source invalidates
                // the entire queue; never downgrade it to a chapter failure or continue fetching.
                throw e
            } catch (e: Exception) {
                // Preserve partial progress for retry, and continue with the remaining queue.
                downloadedPages += currentProgress?.downloadedPages ?: 0
                downloadedBytes += currentProgress?.downloadedBytes ?: 0L
                failures += ComicOfflineBatchChapterFailure(
                    chapterTitle = chapter.title,
                    failureType = e.javaClass.simpleName.ifBlank { "Exception" },
                )
                publish(chapter.title)
            }
        }

        publish(null)
        return ComicOfflineBatchDownloadResult(
            completedChapters = completedChapters,
            totalChapters = chapters.size,
            downloadedPages = downloadedPages,
            totalPages = totalPages,
            downloadedBytes = downloadedBytes,
            failures = failures,
        )
    }

    private fun validateQueue(chapters: List<ComicChapter>, workTitle: String, sourceScope: String) {
        require(chapters.isNotEmpty() && chapters.size <= MAX_BATCH_CHAPTERS) {
            "Select between 1 and $MAX_BATCH_CHAPTERS chapters"
        }
        require(workTitle.isNotBlank() && workTitle.length <= MAX_TITLE_LENGTH) {
            "Invalid comic work title"
        }
        require(sourceScope.isNotBlank() && sourceScope.length <= MAX_SOURCE_SCOPE_LENGTH) {
            "Invalid comic source scope"
        }
        val first = chapters.first()
        require(first.sourceId.isNotBlank() && first.sourceId.length <= MAX_SOURCE_ID_LENGTH)
        require(first.workUrl.isNotBlank() && first.workUrl.length <= MAX_URL_LENGTH)
        require(chapters.all { chapter ->
            chapter.sourceId == first.sourceId &&
                chapter.workUrl == first.workUrl &&
                chapter.title.isNotBlank() && chapter.title.length <= MAX_TITLE_LENGTH &&
                chapter.url.isNotBlank() && chapter.url.length <= MAX_URL_LENGTH &&
                chapter.ordinal in 0..MAX_PAGES
        }) { "A batch queue must contain chapters from one comic work" }
        require(chapters.map { it.url }.distinct().size == chapters.size) {
            "Duplicate comic chapter URL"
        }
        require(chapters.map { it.ordinal }.distinct().size == chapters.size) {
            "Duplicate comic chapter ordinal"
        }
    }

    private fun validatePages(chapter: ComicChapter, pages: List<ComicPage>) {
        require(pages.isNotEmpty() && pages.size <= MAX_PAGES) {
            "Comic chapter has an invalid page count"
        }
        require(pages.withIndex().all { (index, page) ->
            page.sourceId == chapter.sourceId &&
                page.chapterUrl == chapter.url &&
                page.url.isNotBlank() && page.url.length <= MAX_URL_LENGTH &&
                page.index == index
        }) { "Comic source returned invalid page data for the selected chapter" }
        require(pages.map { it.url }.distinct().size == pages.size) {
            "Comic source returned duplicate page URLs"
        }
    }

    private companion object {
        const val MAX_BATCH_CHAPTERS = 100
        const val MAX_BATCH_PAGES = 50_000
        const val MAX_PAGES = 10_000
        const val MAX_TITLE_LENGTH = 300
        const val MAX_URL_LENGTH = 8192
        const val MAX_SOURCE_ID_LENGTH = 128
        const val MAX_SOURCE_SCOPE_LENGTH = 131_072
    }
}
