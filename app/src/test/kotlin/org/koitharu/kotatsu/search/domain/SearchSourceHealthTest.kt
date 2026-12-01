package org.koitharu.kotatsu.search.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchSourceHealthTest {
    private val source = SearchSourceIdentity.lnreader("test")
    @Test fun emptyIsSuccessAndCancellationIsIgnored() {
        val health = SearchSourceHealth()
        health.record(source, SearchOutcome.EMPTY, 100, 1)
        health.record(source, SearchOutcome.CANCELLED, 200, 2)
        val s = health.snapshot(source)
        assertEquals(1, s.requests)
        assertEquals(1, s.successes)
        assertEquals(0, s.consecutiveFailures)
        assertEquals(SourceHealthState.UNKNOWN, s.state)
    }

    @Test fun repeatedFailuresAndRecovery() {
        val health = SearchSourceHealth()
        repeat(3) { health.record(source, SearchOutcome.TIMEOUT, 1000, it.toLong()) }
        assertEquals(SourceHealthState.UNRELIABLE, health.snapshot(source).state)
        health.record(source, SearchOutcome.RESULTS, 100, 5)
        assertEquals(0, health.snapshot(source).consecutiveFailures)
        assertEquals(5L, health.snapshot(source).lastSuccessEpochMs)
    }

    @Test fun rollingWindowAndIsolation() {
        val health = SearchSourceHealth(windowSize = 3)
        health.record(source, SearchOutcome.FAILED, 1000, 0)
        repeat(3) { health.record(source, SearchOutcome.RESULTS, 100, it.toLong()) }
        assertEquals(3, health.snapshot(source).requests)
        assertEquals(SourceHealthState.HEALTHY, health.snapshot(source).state)
        assertNull(health.snapshot(SearchSourceIdentity.lnreader("other")).successRate)
    }

    @Test fun sourceLimitAndClear() {
        val health = SearchSourceHealth(maxSources = 1)
        health.record(source, SearchOutcome.RESULTS, 100, 1)
        val other = SearchSourceIdentity.lnreader("other")
        health.record(other, SearchOutcome.EMPTY, 50, 2)
        assertEquals(0, health.snapshot(source).requests)
        health.clear()
        assertEquals(0, health.snapshot(other).requests)
    }
}
