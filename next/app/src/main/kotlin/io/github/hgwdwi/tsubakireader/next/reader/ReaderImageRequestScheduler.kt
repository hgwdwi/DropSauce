package io.github.hgwdwi.tsubakireader.next.reader

import java.util.ArrayDeque
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Gives visible reader pages admission priority over speculative prefetch requests.
 *
 * Requests of the same priority remain FIFO. With multiple slots, speculative requests
 * can never consume the final slot, even when lazy composition and explicit prefetch
 * submit work concurrently. Single-slot callers retain FIFO-with-visible-priority.
 * A non-cooperative source fetch is not forcibly interrupted; cancellation releases
 * both the total and speculative accounting when the owner exits.
 */
internal class ReaderImageRequestScheduler(
    private val maxConcurrentRequests: Int,
) {
    private class Waiter(val priority: ReaderImageRequestPriority) {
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
    private var activePrefetch = 0
    private val maxConcurrentPrefetch = (maxConcurrentRequests - 1).coerceAtLeast(1)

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
            release(priority)
        }
    }

    private suspend fun acquire(priority: ReaderImageRequestPriority) {
        val waiter = Waiter(priority)
        val acquiredImmediately = synchronized(lock) {
            val canStart = canGrantLocked(priority) &&
                visibleWaiters.isEmpty() &&
                (priority == ReaderImageRequestPriority.VISIBLE || prefetchWaiters.isEmpty())
            if (canStart) {
                grantLocked(waiter)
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
                    releaseLocked(waiter.priority)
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

    private fun release(priority: ReaderImageRequestPriority) {
        val newlyGranted = synchronized(lock) {
            releaseLocked(priority)
            grantWaitingRequestsLocked()
        }
        newlyGranted.forEach { it.ready.complete(Unit) }
    }

    private fun canGrantLocked(priority: ReaderImageRequestPriority): Boolean =
        activeRequests < maxConcurrentRequests &&
            (priority == ReaderImageRequestPriority.VISIBLE || activePrefetch < maxConcurrentPrefetch)

    private fun grantLocked(waiter: Waiter) {
        check(canGrantLocked(waiter.priority))
        activeRequests += 1
        if (waiter.priority == ReaderImageRequestPriority.PREFETCH) activePrefetch += 1
        waiter.granted = true
    }

    private fun releaseLocked(priority: ReaderImageRequestPriority) {
        check(activeRequests > 0) { "Reader image request permit released without an owner" }
        if (priority == ReaderImageRequestPriority.PREFETCH) {
            check(activePrefetch > 0) { "Speculative permit released without an owner" }
            activePrefetch -= 1
        }
        activeRequests -= 1
    }

    /** Must be called with [lock] held. */
    private fun grantWaitingRequestsLocked(): List<Waiter> {
        val granted = mutableListOf<Waiter>()
        while (activeRequests < maxConcurrentRequests) {
            val next = when {
                visibleWaiters.isNotEmpty() -> visibleWaiters.removeFirst()
                prefetchWaiters.isNotEmpty() && canGrantLocked(ReaderImageRequestPriority.PREFETCH) ->
                    prefetchWaiters.removeFirst()
                else -> null
            } ?: break
            grantLocked(next)
            granted += next
        }
        return granted
    }
}

internal enum class ReaderImageRequestPriority {
    VISIBLE,
    PREFETCH,
}
