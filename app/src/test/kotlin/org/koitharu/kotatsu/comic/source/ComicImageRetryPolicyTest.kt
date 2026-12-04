package org.koitharu.kotatsu.comic.source

import eu.kanade.tachiyomi.network.HttpException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.koitharu.kotatsu.search.domain.SearchFailure
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

class ComicImageRetryPolicyTest {
    @Test
    fun transientFailuresRetryOnceAndReturnSuccessfulResult() = runBlocking {
        val failures = listOf(SocketTimeoutException(), UnknownHostException(), ConnectException(),
            HttpException(503), ComicSourceOperationTimeoutException("image"), IOException("wrapped", SocketTimeoutException()))
        for (failure in failures) {
            var attempts = 0
            var waits = 0
            val result = ComicImageRetryPolicy.load(true, { waits++ }) {
                if (++attempts == 1) throw failure
                "image"
            }
            assertEquals("image", result)
            assertEquals(2, attempts)
            assertEquals(1, waits)
        }
    }

    @Test
    fun permanentAndUnclassifiedFailuresDoNotRetry() = runBlocking {
        val failures = listOf(HttpException(401), HttpException(403), HttpException(404),
            HttpException(429), SSLException("certificate"), IllegalArgumentException("invalid image"),
            IOException("unclassified"), IllegalStateException("invalid response"))
        for (failure in failures) {
            var attempts = 0
            val result = runCatching {
                ComicImageRetryPolicy.load<String>(true, { error("unexpected retry") }) {
                    attempts++
                    throw failure
                }
            }
            assertSame(failure, result.exceptionOrNull())
            assertEquals(1, attempts)
        }
    }

    @Test
    fun backgroundFetchDoesNotRetry() = runBlocking {
        var attempts = 0
        val result = runCatching {
            ComicImageRetryPolicy.load<String>(false, { error("unexpected retry") }) {
                attempts++
                throw HttpException(503)
            }
        }
        assertTrue(result.isFailure)
        assertEquals(1, attempts)
    }

    @Test
    fun secondFailureIsReturnedWithoutAdditionalRetry() = runBlocking {
        var attempts = 0
        val second = HttpException(502)
        val result = runCatching {
            ComicImageRetryPolicy.load<String>(true, {}) {
                if (++attempts == 1) throw SocketTimeoutException()
                throw second
            }
        }
        assertSame(second, result.exceptionOrNull())
        assertEquals(2, attempts)
    }

    @Test
    fun cancellationDuringBackoffStopsBeforeSecondFetch() = runBlocking {
        var attempts = 0
        val cancellation = CancellationException("cancelled")
        val result = runCatching {
            ComicImageRetryPolicy.load<String>(true, { throw cancellation }) {
                attempts++
                throw SocketTimeoutException()
            }
        }
        assertSame(cancellation, result.exceptionOrNull())
        assertEquals(1, attempts)
    }

    @Test
    fun classificationPreservesHttpAndValidationCategories() {
        assertEquals(SearchFailure.RATE_LIMIT, ComicImageRetryPolicy.classify(HttpException(429)))
        assertEquals(SearchFailure.TIMEOUT, ComicImageRetryPolicy.classify(ComicSourceOperationTimeoutException("image")))
        assertEquals(SearchFailure.PARSE, ComicImageRetryPolicy.classify(IllegalArgumentException("invalid image")))
    }
}
