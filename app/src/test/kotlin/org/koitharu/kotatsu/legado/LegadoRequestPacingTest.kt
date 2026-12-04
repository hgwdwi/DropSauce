package org.koitharu.kotatsu.legado

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.*
import org.junit.Test

class LegadoRequestPacingTest {
    @Test fun acceptsAllObservedRateFormatsAndConservativelyRoundsUp() {
        val cases = mapOf("1000" to 1000L, "1200" to 1200L, "6/1200" to 200L,
            "3/2000" to 667L, "1/1" to 1L, "100/1" to 1L)
        cases.forEach { (raw, expected) ->
            assertEquals(raw, expected, LegadoRequestRate.parse(JsonPrimitive(raw)))
        }
        assertEquals(1000L, LegadoRequestRate.parse(JsonPrimitive(1000)))
        assertNull(LegadoRequestRate.parse(null))
        assertNull(LegadoRequestRate.parse(JsonPrimitive("")))
    }

    @Test fun malformedDynamicOrUnboundedRatesFailClosed() {
        listOf("0", "-1", "60001", "0/1200", "6/0", "101/1200", "1/60001",
            "1.5", "1/2/3", "1 / 2", "@js:1").forEach { raw ->
            assertTrue(raw, runCatching { LegadoRequestRate.parse(JsonPrimitive(raw)) }.isFailure)
        }
        listOf("true", "{}", "[]").forEach { raw ->
            assertTrue(raw, runCatching { LegadoRequestRate.parse(Json.parseToJsonElement(raw)) }.isFailure)
        }
    }

    @Test fun firstAdmissionIsImmediateAndSubsequentCallsArePaced() = runBlocking {
        var now = 0L
        val waits = mutableListOf<Long>()
        val pacer = LegadoRequestPacer(200, { now }) { ms ->
            waits += ms
            now += ms * 1_000_000
        }
        pacer.awaitTurn()
        assertTrue(waits.isEmpty())
        now += 50_000_000
        pacer.awaitTurn()
        pacer.awaitTurn()
        assertEquals(listOf(150L, 200L), waits)
        assertEquals(400_000_000L, now)
    }

    @Test fun tighteningCannotRelaxAnExistingGate() = runBlocking {
        var now = 0L
        val waits = mutableListOf<Long>()
        val pacer = LegadoRequestPacer(200, { now }) { ms ->
            waits += ms
            now += ms * 1_000_000
        }
        pacer.awaitTurn()
        pacer.tighten(1000)
        pacer.tighten(10)
        pacer.awaitTurn()
        assertEquals(listOf(1000L), waits)
    }

    @Test fun cancelledWaitDoesNotConsumeAdmissionOrLeaveMutexLocked() = runBlocking {
        var now = 0L
        var cancel = true
        val waits = mutableListOf<Long>()
        val pacer = LegadoRequestPacer(200, { now }) { ms ->
            waits += ms
            if (cancel) throw CancellationException("fixture")
            now += ms * 1_000_000
        }
        pacer.awaitTurn()
        assertTrue(runCatching { pacer.awaitTurn() }.exceptionOrNull() is CancellationException)
        cancel = false
        pacer.awaitTurn()
        assertEquals(listOf(200L, 200L), waits)
        assertEquals(200_000_000L, now)
    }

    @Test fun earlyWakeAndFractionalMillisecondDoNotAdmitPrematurely() = runBlocking {
        var now = 0L
        val waits = mutableListOf<Long>()
        val pacer = LegadoRequestPacer(2, { now }) { ms ->
            waits += ms
            now += if (waits.size == 1) 500_000L else ms * 1_000_000
        }
        pacer.awaitTurn()
        now += 1_100_000L
        pacer.awaitTurn()
        assertEquals(listOf(1L, 1L), waits)
        assertTrue(now >= 2_000_000L)
    }
}
