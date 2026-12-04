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
            if (!allowRetry || classify(error) !in transientFailures) throw error
            waitBeforeRetry()
            currentCoroutineContext().ensureActive()
            return fetch()
        }
    }

    private val transientFailures = setOf(
        SearchFailure.TIMEOUT,
        SearchFailure.DNS,
        SearchFailure.CONNECTION,
        SearchFailure.SERVER,
    )
}
