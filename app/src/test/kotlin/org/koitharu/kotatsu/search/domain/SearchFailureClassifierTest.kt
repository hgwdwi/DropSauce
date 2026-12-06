package org.koitharu.kotatsu.search.domain

import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.SocketException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.decodeFromString
import org.junit.Assert.*
import org.junit.Test

class SearchFailureClassifierTest {
    @Test fun classifiesNetworkAndWrappedFailures() {
        assertEquals(SearchFailure.DNS, SearchFailure.classify(IOException("wrapper", UnknownHostException())))
        assertEquals(SearchFailure.TIMEOUT, SearchFailure.classify(SocketTimeoutException()))
        assertEquals(SearchFailure.CONNECTION, SearchFailure.classify(ConnectException()))
        assertEquals(SearchFailure.TLS, SearchFailure.classify(SSLException("certificate")))
        assertEquals(SearchFailure.IO, SearchFailure.classify(IOException()))
        assertEquals(SearchFailure.CANCELLED, SearchFailure.classify(CancellationException()))
    }

    @Test fun classifiesSocketAbortAndResetWithoutTreatingArbitraryIoAsConnectionFailure() {
        for (message in listOf("Software caused connection abort", "Connection reset", "Broken pipe")) {
            assertEquals(SearchFailure.CONNECTION, SearchFailure.classify(SocketException(message)))
            assertEquals(SearchFailure.CONNECTION, SearchFailure.classify(IOException("wrapper", SocketException(message))))
        }
        assertEquals(SearchFailure.IO, SearchFailure.classify(IOException("Connection reset")))
    }

    @Test fun classifiesHttpStatusWithoutGuessingFromMessage() {
        val expected = mapOf(401 to SearchFailure.AUTHENTICATION, 403 to SearchFailure.FORBIDDEN,
            404 to SearchFailure.NOT_FOUND, 410 to SearchFailure.NOT_FOUND, 429 to SearchFailure.RATE_LIMIT,
            408 to SearchFailure.TIMEOUT, 504 to SearchFailure.TIMEOUT, 503 to SearchFailure.SERVER,
            400 to SearchFailure.UNKNOWN)
        expected.forEach { (code, kind) -> assertEquals(kind, SearchFailure.fromHttp(code)) }
        assertEquals(SearchFailure.UNKNOWN, SearchFailure.classify(IllegalStateException("HTTP 403")))
    }

    @Test fun failureCategoryIsClearedAfterSuccessfulObservation() {
        val ledger = SearchHealthLedger()
        val source = SearchSourceIdentity.lnreader("fixture")
        ledger.record(source, SearchOutcome.FAILED, 20, 100, SearchFailure.DNS)
        assertEquals(SearchFailure.DNS, ledger.summary(source, 100).lastFailure)
        ledger.record(source, SearchOutcome.CANCELLED, 20, 101, SearchFailure.CANCELLED)
        assertEquals(1, ledger.summary(source, 101).health.requests)
        ledger.record(source, SearchOutcome.RESULTS, 20, 102)
        assertNull(ledger.summary(source, 102).lastFailure)
    }

    @Test fun oldLedgerWithoutFailureFieldRemainsReadable() {
        val source = SearchSourceIdentity.lnreader("fixture")
        val key = SearchHealthLedger.key(source)
        val old = """{"version":1,"entries":[{"key":"$key","samples":[{"outcome":"FAILED","durationMs":20,"epochMs":100}]}]}"""
        val ledger = SearchHealthLedger()
        ledger.restore(Json.decodeFromString<SearchHealthLedger.Disk>(old), 100)
        assertEquals(1, ledger.summary(source, 100).failed)
        assertNull(ledger.summary(source, 100).lastFailure)
    }
}
