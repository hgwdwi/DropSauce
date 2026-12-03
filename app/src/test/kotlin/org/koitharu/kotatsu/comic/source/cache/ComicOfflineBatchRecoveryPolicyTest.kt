package org.koitharu.kotatsu.comic.source.cache

import androidx.work.WorkInfo
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.UUID

class ComicOfflineBatchRecoveryPolicyTest {

    private fun snapshot(state: WorkInfo.State, id: String = UUID.randomUUID().toString()) =
        ComicOfflineBatchWorkSnapshot(id, state)

    @Test
    fun activeRequestIsKeptAndItsIdIsAdoptedWhenRecordedIdIsStale() {
        val active = snapshot(WorkInfo.State.RUNNING)

        val decision = decideComicOfflineBatchRecovery(
            recordedRequestId = UUID.randomUUID().toString(),
            workInfos = listOf(snapshot(WorkInfo.State.CANCELLED), active),
        )

        assertEquals(
            ComicOfflineBatchRecoveryDecision.KeepActiveRequest(active.id),
            decision,
        )
    }

    @Test
    fun blockedRequestIsStillActiveAndMustNotBeReEnqueued() {
        val blocked = snapshot(WorkInfo.State.BLOCKED)

        val decision = decideComicOfflineBatchRecovery(
            recordedRequestId = null,
            workInfos = listOf(blocked),
        )

        assertEquals(
            ComicOfflineBatchRecoveryDecision.KeepActiveRequest(blocked.id),
            decision,
        )
    }

    @Test
    fun enqueuedRequestIsKeptWithoutCreatingDuplicateWork() {
        val enqueued = snapshot(WorkInfo.State.ENQUEUED)

        val decision = decideComicOfflineBatchRecovery(
            recordedRequestId = enqueued.id,
            workInfos = listOf(enqueued),
        )

        assertEquals(
            ComicOfflineBatchRecoveryDecision.KeepActiveRequest(enqueued.id),
            decision,
        )
    }

    @Test
    fun recordedCancelledRequestMarksDurableJobCancelled() {
        val cancelled = snapshot(WorkInfo.State.CANCELLED)

        val decision = decideComicOfflineBatchRecovery(
            recordedRequestId = cancelled.id,
            workInfos = listOf(cancelled),
        )

        assertEquals(ComicOfflineBatchRecoveryDecision.MarkCancelled, decision)
    }

    @Test
    fun recordedFailedOrSucceededRequestWithNonTerminalJobIsAStateMismatch() {
        listOf(WorkInfo.State.FAILED, WorkInfo.State.SUCCEEDED).forEach { state ->
            val finished = snapshot(state)

            val decision = decideComicOfflineBatchRecovery(
                recordedRequestId = finished.id,
                workInfos = listOf(finished),
            )

            assertEquals(ComicOfflineBatchRecoveryDecision.MarkFailed, decision)
        }
    }

    @Test
    fun missingRecordedRequestIsReEnqueued() {
        val decision = decideComicOfflineBatchRecovery(
            recordedRequestId = UUID.randomUUID().toString(),
            workInfos = emptyList(),
        )

        assertEquals(ComicOfflineBatchRecoveryDecision.EnqueueReplacement, decision)
    }

    @Test
    fun absentRecordedRequestIsReEnqueued() {
        val decision = decideComicOfflineBatchRecovery(
            recordedRequestId = null,
            workInfos = listOf(snapshot(WorkInfo.State.CANCELLED)),
        )

        assertEquals(ComicOfflineBatchRecoveryDecision.EnqueueReplacement, decision)
    }

    @Test
    fun oldTerminalRequestDoesNotOverrideNewActiveRequest() {
        val old = snapshot(WorkInfo.State.FAILED)
        val current = snapshot(WorkInfo.State.ENQUEUED)

        val decision = decideComicOfflineBatchRecovery(
            recordedRequestId = old.id,
            workInfos = listOf(old, current),
        )

        assertEquals(
            ComicOfflineBatchRecoveryDecision.KeepActiveRequest(current.id),
            decision,
        )
    }
}
