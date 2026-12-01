package org.koitharu.kotatsu.stats.data

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicLong

/** Process-local barrier for native collector writes and explicit statistics clearing. */
internal object NativeStatsWriteGate {
    private val generation = AtomicLong()
    private val mutex = Mutex()

    fun token(): Long = generation.get()

    suspend fun write(token: Long, action: suspend () -> Unit) {
        mutex.withLock {
            if (token == generation.get()) action()
        }
    }

    suspend fun clear(action: suspend () -> Unit) {
        mutex.withLock {
            generation.incrementAndGet()
            action()
        }
    }
}
