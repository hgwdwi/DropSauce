package org.koitharu.kotatsu.stats.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class NativeStatsWriteGateTest {
    @Test fun rejectsQueuedWriteFromBeforeClear() = runBlocking {
        val old = NativeStatsWriteGate.token()
        var count = 0
        NativeStatsWriteGate.clear { count = 0 }
        NativeStatsWriteGate.write(old) { count++ }
        assertEquals(0, count)
        NativeStatsWriteGate.write(NativeStatsWriteGate.token()) { count++ }
        assertEquals(1, count)
    }

    @Test fun clearWaitsForInFlightWrite() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val token = NativeStatsWriteGate.token()
        var count = 0
        val writer = launch {
            NativeStatsWriteGate.write(token) {
                entered.complete(Unit)
                release.await()
                count++
            }
        }
        entered.await()
        val clearer = launch { NativeStatsWriteGate.clear { count = 0 } }
        assertFalse(clearer.isCompleted)
        release.complete(Unit)
        writer.join()
        clearer.join()
        NativeStatsWriteGate.write(token) { count++ }
        assertEquals(0, count)
    }
}
