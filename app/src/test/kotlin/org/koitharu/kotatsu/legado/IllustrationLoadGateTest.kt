package org.koitharu.kotatsu.legado

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class IllustrationLoadGateTest {
    @Test fun sameKeySerializesAndOtherKeysRespectPermitLimit() = runBlocking {
        val gate = IllustrationLoadGate<String>(2)
        val release = CompletableDeferred<Unit>()
        val first = CompletableDeferred<Unit>()
        val second = CompletableDeferred<Unit>()
        var active = 0
        var peak = 0
        val a = launch {
            gate.withKey("a") {
                gate.withDecodePermit {
                    active++
                    peak = maxOf(peak, active)
                    first.complete(Unit)
                    try { release.await() } finally { active-- }
                }
            }
        }
        first.await()
        val duplicate = async { gate.withKey("a") { "duplicate" } }
        val b = launch {
            gate.withKey("b") {
                gate.withDecodePermit {
                    active++
                    peak = maxOf(peak, active)
                    second.complete(Unit)
                    try { release.await() } finally { active-- }
                }
            }
        }
        second.await()
        val c = async { gate.withKey("c") { gate.withDecodePermit { "third" } } }
        yield()
        assertFalse(duplicate.isCompleted)
        assertFalse(c.isCompleted)
        assertEquals(2, peak)
        release.complete(Unit)
        a.join()
        b.join()
        assertEquals("duplicate", duplicate.await())
        assertEquals("third", c.await())
        assertEquals(0, gate.activeKeys())
    }

    @Test fun cancellationReleasesKeyAndPermitForWaitingCaller() = runBlocking {
        val gate = IllustrationLoadGate<String>(1)
        val entered = CompletableDeferred<Unit>()
        val never = CompletableDeferred<Unit>()
        val owner = launch {
            gate.withKey("a") {
                gate.withDecodePermit {
                    entered.complete(Unit)
                    never.await()
                }
            }
        }
        entered.await()
        val waiter = async { gate.withKey("a") { gate.withDecodePermit { 42 } } }
        yield()
        owner.cancelAndJoin()
        assertEquals(42, waiter.await())
        assertEquals(0, gate.activeKeys())
        assertEquals(7, gate.withKey("b") { gate.withDecodePermit { 7 } })
    }

    @Test fun exceptionDoesNotRetainCoordinationState() = runBlocking {
        val gate = IllustrationLoadGate<String>(1)
        assertTrue(runCatching { gate.withKey("x") { gate.withDecodePermit { error("fixture") } } }.isFailure)
        assertEquals(0, gate.activeKeys())
        assertEquals("ok", gate.withKey("x") { gate.withDecodePermit { "ok" } })
    }
}
