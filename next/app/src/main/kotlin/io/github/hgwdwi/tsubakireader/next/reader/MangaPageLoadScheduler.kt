package io.github.hgwdwi.tsubakireader.next.reader

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Keeps only the newest chapter/page prefetch plan alive.
 *
 * Visible page loads are owned by the reader composables. They call [cancelPrefetch]
 * before starting, so speculative work cannot occupy both global download slots.
 * Prefetch is deliberately sequential: the rolling plan includes at most two forward
 * neighbors and one backward neighbor, in next/previous/farther order. The global
 * request scheduler also reserves capacity for visible work across all reader loads.
 */
class MangaPageLoadScheduler(
    private val scope: CoroutineScope,
    private val lookAheadPages: Int = DEFAULT_LOOK_AHEAD_PAGES,
    private val loadPage: suspend (MangaReaderSession, Int) -> Unit,
) {
    private val monitor = Any()
    private val prefetchMutex = Mutex()
    private var prefetchJob: Job? = null

    init {
        require(lookAheadPages in 1..MAX_LOOK_AHEAD_PAGES) {
            "Prefetch may look ahead by one or two pages only"
        }
    }

    /**
     * Replaces any older plan with the latest logical reading position.
     * Reading direction is intentionally not applied here: session page indices
     * are already normalized to logical source order.
     */
    fun schedule(session: MangaReaderSession, currentPage: Int) {
        val anchor = restorePage(currentPage, session.pages.size)
        synchronized(monitor) {
            prefetchJob?.cancel()
            prefetchJob = scope.launch {
                val targets = prefetchPositions(anchor, session.pages.size, lookAheadPages)
                for (target in targets) {
                    currentCoroutineContext().ensureActive()
                    try {
                        // A cancelled source adapter may finish a blocking socket read before
                        // observing cancellation. The mutex prevents a replacement plan from
                        // starting a second speculative request during that cleanup window.
                        prefetchMutex.withLock {
                            currentCoroutineContext().ensureActive()
                            loadPage(session, target)
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // A failed speculative page must not block the next page or
                        // affect the visible page's independent retry path.
                    }
                }
            }
        }
    }

    /** Cancels speculative work without touching visible page requests. */
    fun cancelPrefetch() {
        synchronized(monitor) {
            prefetchJob?.cancel()
            prefetchJob = null
        }
    }

    /** Called when the reader screen leaves composition. */
    fun cancelAll() = cancelPrefetch()

    companion object {
        const val DEFAULT_LOOK_AHEAD_PAGES = 2
        const val MAX_LOOK_AHEAD_PAGES = 2
    }
}
