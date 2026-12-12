package io.github.hgwdwi.tsubakireader.next.reader

import kotlinx.coroutines.sync.Semaphore

/**
 * Bounds concurrent native Bitmap allocations across all reader pages and tile lists.
 *
 * Waiting is cancellable. A permit is always released after the decode block completes
 * or throws, including when the composable that requested it leaves composition.
 */
internal class ReaderImageDecodeScheduler(maxConcurrentDecodes: Int) {
    init {
        require(maxConcurrentDecodes > 0)
    }

    private val permits = Semaphore(maxConcurrentDecodes)

    suspend fun <T> withPermit(block: suspend () -> T): T {
        permits.acquire()
        try {
            return block()
        } finally {
            permits.release()
        }
    }

    companion object {
        val shared = ReaderImageDecodeScheduler(maxConcurrentDecodes = 2)
    }
}
