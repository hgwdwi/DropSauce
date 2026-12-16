package io.github.hgwdwi.tsubakireader.next.reader

import java.util.ArrayDeque
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Gives visible reader pages admission priority over speculative prefetch requests.
 *
 * Requests of the same priority remain FIFO. A prefetch already inside a non-cooperative
 * source fetch is not forcibly interrupted; queued prefetches never jump ahead of a visible
 * request, and cancellation removes a queued prefetch without leaking a permit.
 */
internal class ReaderImageRequestScheduler(
    private val maxConcurrentRequests: Int,
) {
    private class Waiter {
        val ready = CompletableDeferred<Unit>()
        var granted = false
    }

    init {
        require(maxConcurrentRequests > 0)
    }

    private val lock = Any()
    private val visibleWaiters = ArrayDeque<Waiter>()
    private val prefetchWaiters = ArrayDeque<Waiter>()
    private var activeRequests = 0

    internal val queuedVisibleRequests: Int
        get() = synchronized(lock) { visibleWaiters.size }

    internal val queuedPrefetchRequests: Int
        get() = synchronized(lock) { prefetchWaiters.size }

    internal val activeRequestCount: Int
        get() = synchronized(lock) { activeRequests }

    suspend fun <T> withPermit(
        priority: ReaderImageRequestPriority,
        block: suspend () -> T,
    ): T {
        acquire(priority)
        try {
            currentCoroutineContext().ensureActive()
            return block()
        } finally {
            release()
        }
    }

    private suspend fun acquire(priority: ReaderImageRequestPriority) {
        val waiter = Waiter()
        val acquiredImmediately = synchronized(lock) {
            val canStart = activeRequests < maxConcurrentRequests &&
                visibleWaiters.isEmpty() &&
                (priority == ReaderImageRequestPriority.VISIBLE || prefetchWaiters.isEmpty())
            if (canStart) {
                activeRequests += 1
                waiter.granted = true
                true
            } else {
                if (priority == ReaderImageRequestPriority.VISIBLE) {
                    visibleWaiters.addLast(waiter)
                } else {
                    prefetchWaiters.addLast(waiter)
                }
                false
            }
        }
        if (acquiredImmediately) return

        try {
            waiter.ready.await()
        } catch (cancelled: CancellationException) {
            val newlyGranted = synchronized(lock) {
                if (waiter.granted) {
                    activeRequests -= 1
                    waiter.granted = false
                } else {
                    visibleWaiters.remove(waiter)
                    prefetchWaiters.remove(waiter)
                }
                grantWaitingRequestsLocked()
            }
            newlyGranted.forEach { it.ready.complete(Unit) }
            throw cancelled
        }
    }

    private fun release() {
        val newlyGranted = synchronized(lock) {
            check(activeRequests > 0) { "Reader image request permit released without an owner" }
            activeRequests -= 1
            grantWaitingRequestsLocked()
        }
        newlyGranted.forEach { it.ready.complete(Unit) }
    }

    /** Must be called with [lock] held. */
    private fun grantWaitingRequestsLocked(): List<Waiter> {
        val granted = mutableListOf<Waiter>()
        while (activeRequests < maxConcurrentRequests) {
            val next = when {
                visibleWaiters.isNotEmpty() -> visibleWaiters.removeFirst()
                prefetchWaiters.isNotEmpty() -> prefetchWaiters.removeFirst()
                else -> null
            } ?: break
            activeRequests += 1
            next.granted = true
            granted += next
        }
        return granted
    }
}

internal enum class ReaderImageRequestPriority {
    VISIBLE,
    PREFETCH,
}
