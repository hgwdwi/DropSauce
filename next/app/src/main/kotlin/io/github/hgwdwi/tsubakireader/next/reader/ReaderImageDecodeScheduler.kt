package io.github.hgwdwi.tsubakireader.next.reader

import android.graphics.Bitmap
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Atomically reserves weighted memory units. A queued large decode never holds a
 * partial reservation that could block a smaller visible decode from using free memory.
 */
private class ReaderPixelMemoryBudget(private val maxUnits: Int) {
    private data class Waiter(
        val units: Int,
        val ready: CompletableDeferred<Unit> = CompletableDeferred(),
        var granted: Boolean = false,
    )

    private val lock = Mutex()
    private val waiters = ArrayDeque<Waiter>()
    private var availableUnits = maxUnits

    suspend fun acquire(units: Int) {
        require(units in 1..maxUnits)
        val waiter = Waiter(units)
        val acquiredImmediately = lock.withLock {
            if (waiters.isEmpty() && availableUnits >= units) {
                availableUnits -= units
                waiter.granted = true
                true
            } else {
                waiters.addLast(waiter)
                false
            }
        }
        if (acquiredImmediately) return

        try {
            waiter.ready.await()
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) {
                lock.withLock {
                    if (waiter.granted) {
                        availableUnits += units
                        waiter.granted = false
                    } else {
                        waiters.remove(waiter)
                    }
                    grantWaitingDecodes()
                }
            }
            throw cancelled
        }
    }

    suspend fun release(units: Int) {
        withContext(NonCancellable) {
            lock.withLock {
                availableUnits += units
                check(availableUnits <= maxUnits) { "Reader pixel budget released more than it reserved" }
                grantWaitingDecodes()
            }
        }
    }

    /** Must be called with [lock] held. */
    private fun grantWaitingDecodes() {
        while (waiters.isNotEmpty()) {
            val next = waiters.first()
            if (availableUnits < next.units) return
            waiters.removeFirst()
            availableUnits -= next.units
            next.granted = true
            next.ready.complete(Unit)
        }
    }
}

/**
 * Bounds concurrent native Bitmap allocations by both decode count and estimated
 * peak pixel memory. One memory unit represents one million pixel-equivalents.
 *
 * Large AVIF decodes reserve more memory units because source planes and a full-size
 * fallback bitmap may coexist with the bounded Android output.
 */
internal class ReaderImageDecodeScheduler(
    maxConcurrentDecodes: Int,
    maxPixelUnits: Int = DEFAULT_MAX_PIXEL_UNITS,
) {
    init {
        require(maxConcurrentDecodes > 0)
        require(maxPixelUnits > 0)
    }

    private val concurrentPermits = Semaphore(maxConcurrentDecodes)
    private val pixelBudget = ReaderPixelMemoryBudget(maxPixelUnits)
    private val capacity = maxPixelUnits

    suspend fun <T> withPermit(
        expectedPixels: Long = PIXEL_UNIT,
        block: suspend () -> T,
    ): T {
        val safePixels = expectedPixels.coerceAtLeast(1L)
        val requiredUnits = ((safePixels + PIXEL_UNIT - 1L) / PIXEL_UNIT)
            .coerceAtMost(capacity.toLong())
            .toInt()
            .coerceAtLeast(1)

        concurrentPermits.acquire()
        var pixelBudgetAcquired = false
        try {
            pixelBudget.acquire(requiredUnits)
            pixelBudgetAcquired = true
            return block()
        } finally {
            if (pixelBudgetAcquired) pixelBudget.release(requiredUnits)
            concurrentPermits.release()
        }
    }

    companion object {
        const val PIXEL_UNIT = 1_000_000L
        const val DEFAULT_MAX_PIXEL_UNITS = 32

        val shared = ReaderImageDecodeScheduler(maxConcurrentDecodes = 2)
    }
}

/**
 * Creates a bitmap lease without leaking a native allocation if the requesting
 * composable is cancelled while withContext is dispatching the decode result back.
 */
internal suspend fun decodeReaderBitmap(
    expectedPixels: Long = ReaderImageDecodeScheduler.PIXEL_UNIT,
    decode: () -> Bitmap,
): ReaderBitmapLease {
    val decodedBitmap = AtomicReference<Bitmap?>()
    try {
        val bitmap = ReaderImageDecodeScheduler.shared.withPermit(expectedPixels) {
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
