package org.koitharu.kotatsu.comic.source

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import org.koitharu.kotatsu.search.domain.SearchFailure

/** At most one retry of an explicit foreground image fetch; never retry decoding or cache writes. */
internal object ComicImageRetryPolicy {
    fun classify(error: Throwable): SearchFailure = when (error) {
        is ComicSourceOperationTimeoutException -> SearchFailure.TIMEOUT
        is ComicNetworkUnavailableException -> SearchFailure.CONNECTION
        is IllegalArgumentException -> SearchFailure.PARSE
        else -> SearchFailure.classify(error)
    }

    suspend fun <T> load(
        allowRetry: Boolean,
        waitBeforeRetry: suspend () -> Unit = { delay(750) },
        fetch: suspend () -> T,
    ): T {
        currentCoroutineContext().ensureActive()
        try {
            return fetch()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            if (!allowRetry || error is ComicNetworkUnavailableException || !isTransient(classify(error))) throw error
            waitBeforeRetry()
            currentCoroutineContext().ensureActive()
            return fetch()
        }
    }

    fun isTransient(failure: SearchFailure): Boolean = failure in transientFailures

    private val transientFailures = setOf(
        SearchFailure.TIMEOUT,
        SearchFailure.DNS,
        SearchFailure.CONNECTION,
        SearchFailure.SERVER,
    )
}
