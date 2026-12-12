package io.github.hgwdwi.tsubakireader.next.reader

import android.graphics.Bitmap
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext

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

/**
 * Creates a bitmap lease without leaking a native allocation if the requesting
 * composable is cancelled while withContext is dispatching the decode result back.
 */
internal suspend fun decodeReaderBitmap(decode: () -> Bitmap): ReaderBitmapLease {
    val decodedBitmap = AtomicReference<Bitmap?>()
    try {
        val bitmap = ReaderImageDecodeScheduler.shared.withPermit {
            withContext(Dispatchers.IO) {
                decode().also { decodedBitmap.set(it) }
            }
        }
        val lease = ReaderBitmapLease(bitmap)
        decodedBitmap.compareAndSet(bitmap, null)
        return lease
    } finally {
        decodedBitmap.getAndSet(null)?.let { bitmap ->
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }
}
