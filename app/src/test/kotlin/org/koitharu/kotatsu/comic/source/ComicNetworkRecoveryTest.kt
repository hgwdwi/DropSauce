package org.koitharu.kotatsu.comic.source

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.koitharu.kotatsu.search.domain.SearchFailure

class ComicNetworkRecoveryTest {
    private fun failed(reason: SearchFailure = SearchFailure.CONNECTION, epoch: Long = 0) =
        ComicFailedPage(4, 2, epoch, reason)

    @Test fun initialOnlineDoesNotTriggerRecovery() {
        val state = ComicNetworkRecovery().observe(true)
        assertFalse(state.shouldResume(failed(), 4, 2))
        assertEquals(0L, state.reconnectEpoch)
    }

    @Test fun offlineToOnlineResumesCurrentTransientFailureOncePerAttempt() {
        val state = ComicNetworkRecovery().observe(false).observe(true).observe(true)
        assertEquals(1L, state.reconnectEpoch)
        assertTrue(state.shouldResume(failed(), 4, 2))
        assertFalse(state.shouldResume(failed(), 4, 3))
        assertFalse(state.shouldResume(failed(epoch = 1), 4, 2))
    }

    @Test fun stalePageAndPermanentFailuresNeverResume() {
        val state = ComicNetworkRecovery().observe(false).observe(true)
        assertFalse(state.shouldResume(failed(), 5, 2))
        for (reason in listOf(SearchFailure.FORBIDDEN, SearchFailure.AUTHENTICATION, SearchFailure.PARSE,
            SearchFailure.RATE_LIMIT, SearchFailure.TLS)) {
            assertFalse(state.shouldResume(failed(reason), 4, 2))
        }
    }

    @Test fun unknownConnectivityDoesNotInventAnOutage() {
        val state = ComicNetworkRecovery().observe(null).observe(true)
        assertEquals(0L, state.reconnectEpoch)
        assertFalse(state.shouldResume(failed(), 4, 2))
        assertNull(ComicNetworkRecovery().observe(null).online)
    }

    @Test fun subsequentOutageAllowsNewRecoveryButNotWhileOffline() {
        val state = ComicNetworkRecovery().observe(false).observe(true).observe(false)
        assertFalse(state.shouldResume(failed(), 4, 2))
        val recovered = state.observe(true)
        assertEquals(2L, recovered.reconnectEpoch)
        assertTrue(recovered.shouldResume(failed(epoch = 1), 4, 2))
    }

    @Test fun knownOfflineFailureDoesNotScheduleNetworkRetry() = runBlocking {
        var attempts = 0
        val result = runCatching {
            ComicImageRetryPolicy.load<String>(true, { error("unexpected wait") }) {
                attempts++
                throw ComicNetworkUnavailableException()
            }
        }
        assertEquals(1, attempts)
        assertEquals(SearchFailure.CONNECTION, ComicImageRetryPolicy.classify(requireNotNull(result.exceptionOrNull())))
    }
}
