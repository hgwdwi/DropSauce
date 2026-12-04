package org.koitharu.kotatsu.legado

import org.koitharu.kotatsu.search.domain.SearchFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.*
import org.junit.Test

class LegadoBatchSearchTest {
    private fun source(i: Int) = LegadoSourcePreflight.Inspection(
        "Source $i", "https://source$i.example", true, emptyList(), JsonObject(emptyMap()),
    )
    private fun book(source: LegadoSourcePreflight.Inspection, i: Int) =
        LegadoCssReader.Book("Book $i", "${source.url}/book/$i")

    @Test fun isolatesFailuresEmptyResultsAndTimeouts() = runBlocking {
        val sources = (1..4).map(::source)
        val report = LegadoBatchSearch.search(sources, "term", timeoutMs = 200) { s, term ->
            assertEquals("term", term)
            when (s) {
                sources[0] -> listOf(book(s, 1))
                sources[1] -> emptyList()
                sources[2] -> error("synthetic failure")
                else -> { delay(1000); emptyList() }
            }
        }
        assertEquals(sources, report.probes.map { it.source })
        assertEquals(listOf(LegadoBatchSearch.Status.RESULTS, LegadoBatchSearch.Status.EMPTY,
            LegadoBatchSearch.Status.FAILED, LegadoBatchSearch.Status.TIMEOUT),
            report.probes.map { it.status })
        assertEquals(listOf(book(sources[0], 1)), report.probes[0].books)
        assertNull(report.probes[0].failure)
        assertNull(report.probes[1].failure)
        assertEquals(SearchFailure.UNKNOWN, report.probes[2].failure)
        assertEquals(SearchFailure.TIMEOUT, report.probes[3].failure)
    }

    @Test fun typedHttpFailuresAndNetworkFailuresRemainDistinctWithoutRawMessages() = runBlocking {
        val sources = (1..10).map(::source)
        val failures = listOf(
            LegadoSourceFailure.http(401), LegadoSourceFailure.http(403),
            LegadoSourceFailure.http(404), LegadoSourceFailure.http(429),
            LegadoSourceFailure.http(503), java.net.UnknownHostException("private.example"),
            java.net.SocketTimeoutException("private response"),
            javax.net.ssl.SSLException("private certificate"),
            java.io.IOException("private I/O"), IllegalStateException("private rule"),
        )
        val report = LegadoBatchSearch.search(sources, "term") { source, _ ->
            throw failures[sources.indexOf(source)]
        }
        assertEquals(sources, report.probes.map { it.source })
        assertTrue(report.probes.all { it.status == LegadoBatchSearch.Status.FAILED && it.books.isEmpty() })
        assertEquals(listOf(SearchFailure.AUTHENTICATION, SearchFailure.FORBIDDEN,
            SearchFailure.NOT_FOUND, SearchFailure.RATE_LIMIT, SearchFailure.SERVER,
            SearchFailure.DNS, SearchFailure.TIMEOUT, SearchFailure.TLS,
            SearchFailure.IO, SearchFailure.UNKNOWN), report.probes.map { it.failure })
        assertFalse(report.toString().contains("private response"))
        assertFalse(report.toString().contains("private.example"))
    }

    @Test fun wrappedTypedHttpFailureIsNotReducedToGenericIo() {
        val error = java.io.IOException("wrapper", LegadoSourceFailure.http(429))
        assertEquals(SearchFailure.RATE_LIMIT, SearchFailure.classify(error))
    }

    @Test fun capsConcurrencyAndResultsPreservingSourceIdentity() = runBlocking {
        var running = 0
        var peak = 0
        val sources = (1..10).map(::source)
        val report = LegadoBatchSearch.search(sources, "term") { s, _ ->
            running++
            peak = maxOf(peak, running)
            try {
                delay(10)
                listOf(book(s, 1), book(s, 1)) + (2..30).map { book(s, it) }
            } finally { running-- }
        }
        assertEquals(3, peak)
        assertEquals(200, report.probes.sumOf { it.books.size })
        assertTrue(report.probes.all { probe -> probe.books.all { it.url.startsWith(probe.source.url) } })
    }

    @Test fun rejectsInvalidSelectionBeforeFetch() = runBlocking {
        val invalid = listOf(emptyList(), (1..11).map(::source),
            listOf(source(1), source(1)), listOf(source(1).copy(enabled = false)),
            listOf(source(1).copy(issues = listOf("Unsupported"))))
        for (sources in invalid) {
            var called = false
            assertTrue(runCatching {
                LegadoBatchSearch.search(sources, "term") { _, _ -> called = true; emptyList() }
            }.isFailure)
            assertFalse(called)
        }
    }

    @Test fun cancellationPropagatesRatherThanReportingFailure() = runBlocking {
        val result = async {
            LegadoBatchSearch.search(listOf(source(1)), "term") { _, _ ->
                delay(10000)
                emptyList()
            }
        }
        delay(20)
        result.cancelAndJoin()
        assertTrue(result.isCancelled)
        assertTrue(runCatching { result.await() }.exceptionOrNull() is CancellationException)
    }
}
