package io.github.hgwdwi.tsubakireader.next.reader

import android.graphics.Bitmap
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext

/**
 * Atomically reserves weighted memory units. A queued large decode never holds a
 * partial reservation that could block a smaller visible decode from using free memory.
 *
 * Reservations are synchronous to release because Bitmap leases are closed from
 * Compose DisposableEffect, whose onDispose callback cannot suspend.
 */
private class ReaderPixelMemoryBudget(private val maxUnits: Int) {
    private data class Waiter(
        val units: Int,
        val ready: CompletableDeferred<Unit> = CompletableDeferred(),
        var granted: Boolean = false,
    )

    private val lock = Any()
    private val waiters = ArrayDeque<Waiter>()
    private var availableUnits = maxUnits

    val reservedUnits: Int
        get() = synchronized(lock) { maxUnits - availableUnits }

    suspend fun acquire(units: Int) {
        require(units in 1..maxUnits)
        val waiter = Waiter(units)
        val acquiredImmediately = synchronized(lock) {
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
            val newlyGranted = synchronized(lock) {
                if (waiter.granted) {
                    availableUnits += units
                    waiter.granted = false
                } else {
                    waiters.remove(waiter)
                }
                grantWaitingDecodesLocked()
            }
            newlyGranted.forEach { it.ready.complete(Unit) }
            throw cancelled
        }
    }

    fun release(units: Int) {
        require(units in 1..maxUnits)
        val newlyGranted = synchronized(lock) {
            availableUnits += units
            check(availableUnits <= maxUnits) {
                "Reader pixel budget released more than it reserved"
            }
            grantWaitingDecodesLocked()
        }
        newlyGranted.forEach { it.ready.complete(Unit) }
    }

    /** Must be called with [lock] held. */
    private fun grantWaitingDecodesLocked(): List<Waiter> {
        val granted = mutableListOf<Waiter>()
        while (waiters.isNotEmpty()) {
            val next = waiters.first()
            if (availableUnits < next.units) return granted
            waiters.removeFirst()
            availableUnits -= next.units
            next.granted = true
            granted += next
        }
        return granted
    }
}

/**
 * Owns a reservation for decoded native bitmap memory.
 *
 * The reservation may be reduced after a decode when temporary codec allocations
 * are gone, then is released exactly once when the corresponding bitmap is recycled.
 */
internal class ReaderPixelReservation(
    initialUnits: Int,
    private val releaseUnits: (Int) -> Unit,
) : AutoCloseable {
    private val lock = Any()
    private var reservedUnits = initialUnits
    private var closed = false

    fun shrinkToUnits(targetUnits: Int) {
        val released = synchronized(lock) {
            check(!closed) { "Cannot resize a closed reader pixel reservation" }
            require(targetUnits in 1..reservedUnits)
            (reservedUnits - targetUnits).also { reservedUnits = targetUnits }
        }
        if (released > 0) releaseUnits(released)
    }

    override fun close() {
        val released = synchronized(lock) {
            if (closed) {
                0
            } else {
                closed = true
                reservedUnits.also { reservedUnits = 0 }
            }
        }
        if (released > 0) releaseUnits(released)
    }
}

/**
 * Bounds concurrent native Bitmap decoding and retained bitmap memory.
 * One memory unit represents one million pixel-equivalents.
 *
 * The decode semaphore is held only while the codec is running. The weighted pixel
 * reservation remains attached to the returned ReaderBitmapLease until its Bitmap
 * is recycled, so off-screen composed pages cannot silently escape the memory budget.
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

    /** Internal acceptance telemetry; counts both in-flight and retained bitmap reservations. */
    internal val reservedPixelUnits: Int
        get() = pixelBudget.reservedUnits

    internal val maxPixelUnits: Int
        get() = capacity

    internal fun pixelUnitsFor(expectedPixels: Long): Int {
        val safePixels = expectedPixels.coerceAtLeast(1L)
        val units = (safePixels - 1L) / PIXEL_UNIT + 1L
        return units.coerceAtMost(capacity.toLong()).toInt().coerceAtLeast(1)
    }

    suspend fun reservePixels(expectedPixels: Long): ReaderPixelReservation {
        val units = pixelUnitsFor(expectedPixels)
        pixelBudget.acquire(units)
        return ReaderPixelReservation(units, pixelBudget::release)
    }

    suspend fun <T> withDecodePermit(block: suspend () -> T): T {
        concurrentPermits.acquire()
        try {
            return block()
        } finally {
            concurrentPermits.release()
        }
    }

    /**
     * Compatibility helper for tests and short-lived allocations. Production bitmap
     * decoding uses [decodeReaderBitmap], which transfers the reservation to a lease.
     */
    suspend fun <T> withPermit(
        expectedPixels: Long = PIXEL_UNIT,
        block: suspend () -> T,
    ): T {
        val reservation = reservePixels(expectedPixels)
        try {
            return withDecodePermit(block)
        } finally {
            reservation.close()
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
 *
 * [expectedPixels] covers peak codec allocations. [retainedPixels] covers the returned
 * Bitmap and remains reserved until the lease is closed.
 */
internal suspend fun decodeReaderBitmap(
    expectedPixels: Long = ReaderImageDecodeScheduler.PIXEL_UNIT,
    retainedPixels: Long = expectedPixels,
    scheduler: ReaderImageDecodeScheduler = ReaderImageDecodeScheduler.shared,
    decode: () -> Bitmap,
): ReaderBitmapLease {
    require(expectedPixels > 0L)
    require(retainedPixels in 1L..expectedPixels)

    val reservation = scheduler.reservePixels(expectedPixels)
    val decodedBitmap = AtomicReference<Bitmap?>()
    var reservationTransferred = false
    try {
        val bitmap = scheduler.withDecodePermit {
            withContext(Dispatchers.IO) {
                decode().also { decodedBitmap.set(it) }
            }
        }
        reservation.shrinkToUnits(scheduler.pixelUnitsFor(retainedPixels))
        val lease = ReaderBitmapLease(bitmap, reservation)
        decodedBitmap.compareAndSet(bitmap, null)
        reservationTransferred = true
        return lease
    } finally {
        if (!reservationTransferred) reservation.close()
        decodedBitmap.getAndSet(null)?.let { bitmap ->
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }
}


/**
 * Speculative pages warm the encoded cache but must not allocate native Bitmaps until
 * they enter the viewport. Visible pages retain the normal weighted-memory lease.
 */
internal suspend fun decodeReaderBitmapForPriority(
    priority: ReaderImageRequestPriority,
    expectedPixels: Long = ReaderImageDecodeScheduler.PIXEL_UNIT,
    retainedPixels: Long = expectedPixels,
    scheduler: ReaderImageDecodeScheduler = ReaderImageDecodeScheduler.shared,
    decode: () -> Bitmap,
): ReaderBitmapLease? {
    if (priority != ReaderImageRequestPriority.VISIBLE) return null
    return decodeReaderBitmap(
        expectedPixels = expectedPixels,
        retainedPixels = retainedPixels,
        scheduler = scheduler,
        decode = decode,
    )
}
