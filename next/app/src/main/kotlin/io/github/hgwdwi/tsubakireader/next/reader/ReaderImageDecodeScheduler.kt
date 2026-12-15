package io.github.hgwdwi.tsubakireader.next.reader

import android.graphics.Bitmap
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext

/**
 * Bounds concurrent native Bitmap allocations by both decode count and estimated
 * peak pixel memory. One memory unit represents one million pixel-equivalents.
 *
 * Large AVIF decodes can hold source planes while producing a target Bitmap, so
 * callers pass a conservative estimate from image metadata. Requests larger than
 * the whole budget reserve every unit and therefore run exclusively.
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
    private val pixelPermits = Semaphore(maxPixelUnits)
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

        var acquiredPixelUnits = 0
        var acquiredConcurrentSlot = false
        try {
            concurrentPermits.acquire()
            acquiredConcurrentSlot = true
            repeat(requiredUnits) {
                pixelPermits.acquire()
                acquiredPixelUnits++
            }
            return block()
        } finally {
            repeat(acquiredPixelUnits) { pixelPermits.release() }
            if (acquiredConcurrentSlot) concurrentPermits.release()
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
