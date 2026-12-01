package org.koitharu.kotatsu.legado

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull

/** Foreground-only sequential cache preparation. No implicit retries or background jobs. */
internal object OnlineNovelCacheBatch {
    const val MAX_CHAPTERS = 20
    const val CHAPTER_TIMEOUT_MS = 90_000L

    enum class Outcome { REUSED, WRITTEN, FAILED }
    data class Progress(val total: Int, val processed: Int, val written: Int, val reused: Int, val failed: Int)
    data class Report(val progress: Progress, val retained: Int, val stopped: Boolean, val directoryRetained: Boolean, val missingUrls: List<String> = emptyList())

    fun range(start: Int, end: Int, total: Int): IntRange? =
        if (total in 1..10_000 && start in 1..total && end in start..total &&
            end - start + 1 <= MAX_CHAPTERS) (start - 1)..(end - 1) else null

    suspend fun run(
        urls: List<String>,
        stop: () -> Boolean,
        onProgress: (Progress) -> Unit,
        prepare: suspend (String) -> Outcome,
        retained: suspend () -> Set<String>,
        directoryRetained: suspend () -> Boolean,
        timeoutMs: Long = CHAPTER_TIMEOUT_MS,
    ): Report {
        require(urls.size in 1..MAX_CHAPTERS && urls.distinct().size == urls.size)
        require(timeoutMs in 1..CHAPTER_TIMEOUT_MS)
        var progress = Progress(urls.size, 0, 0, 0, 0)
        onProgress(progress)
        for (url in urls) {
            currentCoroutineContext().ensureActive()
            if (stop()) break
            val outcome = try {
                withTimeoutOrNull(timeoutMs) { prepare(url) } ?: Outcome.FAILED
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Outcome.FAILED
            }
            progress = progress.copy(processed = progress.processed + 1,
                written = progress.written + if (outcome == Outcome.WRITTEN) 1 else 0,
                reused = progress.reused + if (outcome == Outcome.REUSED) 1 else 0,
                failed = progress.failed + if (outcome == Outcome.FAILED) 1 else 0)
            onProgress(progress)
        }
        val available = retained()
        return Report(progress, urls.count { it in available }, progress.processed < urls.size,
            directoryRetained(), urls.filterNot { it in available })
    }
}
