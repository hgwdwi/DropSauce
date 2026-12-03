package org.koitharu.kotatsu.comic.source.cache

import androidx.work.WorkInfo

/**
 * A small snapshot keeps WorkManager's persisted request state separate from the durable comic
 * job record, making recovery decisions deterministic and independently testable.
 */
internal data class ComicOfflineBatchWorkSnapshot(
    val id: String,
    val state: WorkInfo.State,
)

internal sealed interface ComicOfflineBatchRecoveryDecision {
    data class KeepActiveRequest(val requestId: String) : ComicOfflineBatchRecoveryDecision
    data object MarkCancelled : ComicOfflineBatchRecoveryDecision
    data object MarkFailed : ComicOfflineBatchRecoveryDecision
    data object EnqueueReplacement : ComicOfflineBatchRecoveryDecision
}

/**
 * Resolves the durable-job / WorkManager state after process recreation.
 *
 * An active request always wins over an older terminal request. This is important when a unique
 * work chain has been replaced: the stale recorded ID must not cause a newer active request to be
 * marked cancelled or failed.
 */
internal fun decideComicOfflineBatchRecovery(
    recordedRequestId: String?,
    workInfos: List<ComicOfflineBatchWorkSnapshot>,
): ComicOfflineBatchRecoveryDecision {
    val active = workInfos.firstOrNull { !it.state.isFinished }
    if (active != null) {
        return ComicOfflineBatchRecoveryDecision.KeepActiveRequest(active.id)
    }

    val recordedRequest = recordedRequestId?.let { id ->
        workInfos.firstOrNull { it.id == id }
    }
    return when (recordedRequest?.state) {
        WorkInfo.State.CANCELLED -> ComicOfflineBatchRecoveryDecision.MarkCancelled
        WorkInfo.State.FAILED,
        WorkInfo.State.SUCCEEDED -> ComicOfflineBatchRecoveryDecision.MarkFailed
        else -> ComicOfflineBatchRecoveryDecision.EnqueueReplacement
    }
}
