package org.koitharu.kotatsu.legado

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

/**
 * One active miss per key, bounded expensive work across keys. No detached jobs:
 * cancellation belongs to the caller and queued callers can retry.
 */
internal class IllustrationLoadGate<K>(parallelism: Int) {
    private class Slot(val mutex: Mutex = Mutex(), var users: Int = 0)
    private val guard = Any()
    private val slots = HashMap<K, Slot>()
    private val permits = Semaphore(parallelism)

    suspend fun <T> withKey(key: K, block: suspend () -> T): T {
        val slot = synchronized(guard) {
            slots.getOrPut(key) { Slot() }.also { it.users++ }
        }
        try {
            return slot.mutex.withLock { block() }
        } finally {
            synchronized(guard) {
                slot.users--
                if (slot.users == 0) slots.remove(key)
            }
        }
    }

    suspend fun <T> withDecodePermit(block: suspend () -> T): T =
        permits.withPermit { block() }

    internal fun activeKeys(): Int = synchronized(guard) { slots.size }
}
