package org.koitharu.kotatsu.comic.source

import org.koitharu.kotatsu.search.domain.SearchFailure
import java.io.IOException

internal class ComicNetworkUnavailableException : IOException("No active internet network")

internal data class ComicFailedPage(
    val page: Int,
    val attempt: Int,
    val startedAtEpoch: Long,
    val reason: SearchFailure,
)

/** Unknown connectivity never blocks requests. Only a known offline-to-online edge permits recovery. */
internal data class ComicNetworkRecovery(
    val online: Boolean? = null,
    val reconnectEpoch: Long = 0,
    private val wasOffline: Boolean = false,
) {
    fun observe(available: Boolean?): ComicNetworkRecovery = when (available) {
        null -> copy(online = null)
        false -> copy(online = false, wasOffline = true)
        true -> copy(online = true, reconnectEpoch = reconnectEpoch + if (wasOffline) 1 else 0, wasOffline = false)
    }

    fun shouldResume(failure: ComicFailedPage, currentPage: Int, currentAttempt: Int): Boolean =
        online == true && reconnectEpoch > failure.startedAtEpoch &&
            failure.page == currentPage && failure.attempt == currentAttempt &&
            ComicImageRetryPolicy.isTransient(failure.reason)
}
