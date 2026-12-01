package org.koitharu.kotatsu.search.domain

import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class SearchHealthLedgerTest {
    private val source = SearchSourceIdentity.lnreader("test")
    private val now = SearchHealthLedger.RETENTION_MS + 10000

    @Test fun successfulLatencyExcludesFailuresAndCancellation() {
        val ledger = SearchHealthLedger()
        listOf(100L, 200L, 300L, 900L).forEach {
            ledger.record(source, SearchOutcome.RESULTS, it, now)
        }
        ledger.record(source, SearchOutcome.EMPTY, 400L, now)
        ledger.record(source, SearchOutcome.TIMEOUT, 45000L, now)
        ledger.record(source, SearchOutcome.FAILED, 2000L, now)
        ledger.record(source, SearchOutcome.CANCELLED, 10L, now)
        val s = ledger.summary(source, now)
        assertEquals(7, s.health.requests)
        assertEquals(5, s.health.successes)
        assertEquals(1, s.empty)
        assertEquals(1, s.failed)
        assertEquals(300L, s.medianMs)
        assertEquals(900L, s.p95Ms)
    }

    @Test fun expiryAndRollingWindow() {
        val ledger = SearchHealthLedger()
        ledger.record(source, SearchOutcome.RESULTS, 100, now - SearchHealthLedger.RETENTION_MS - 1)
        assertEquals(0, ledger.summary(source, now).health.requests)
        repeat(25) { ledger.record(source, SearchOutcome.RESULTS, 100, now) }
        assertEquals(20, ledger.summary(source, now).health.requests)
        ledger.clear()
        assertEquals(0, ledger.summary(source, now).health.requests)
    }

    @Test fun roundTripDoesNotExposeSourceUrl() {
        val privateSource = SearchSourceIdentity.legado("https://example.org/?secret=example")
        val ledger = SearchHealthLedger()
        ledger.record(privateSource, SearchOutcome.EMPTY, 12, now)
        val data = Json.encodeToString(ledger.export(now))
        assertFalse(data.contains("example.org"))
        assertFalse(data.contains("secret"))
        val restored = SearchHealthLedger()
        restored.restore(Json.decodeFromString<SearchHealthLedger.Disk>(data), now)
        assertEquals(1, restored.summary(privateSource, now).health.successes)
        assertEquals(0, restored.summary(source, now).health.requests)
    }

    @Test fun invalidRestoreDoesNotOverwriteExistingStatistics() {
        val ledger = SearchHealthLedger()
        ledger.record(source, SearchOutcome.RESULTS, 12, now)
        val invalid = SearchHealthLedger.Disk(entries = listOf(
            SearchHealthLedger.Entry("invalid", emptyList())))
        assertTrue(runCatching { ledger.restore(invalid, now) }.isFailure)
        assertEquals(1, ledger.summary(source, now).health.requests)
    }

    @Test fun sourceKeysAreNamespacedAndLengthDelimited() {
        assertNotEquals(SearchHealthLedger.key(source), SearchHealthLedger.key(SearchSourceIdentity.legado("test")))
        assertNotEquals(SearchHealthLedger.key(SearchSourceIdentity(SearchEngine.OTHER, "a", "bc")),
            SearchHealthLedger.key(SearchSourceIdentity(SearchEngine.OTHER, "ab", "c")))
    }
}
