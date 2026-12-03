package org.koitharu.kotatsu.comic.source.cache

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koitharu.kotatsu.comic.source.ComicChapter
import org.koitharu.kotatsu.comic.source.mangaWorkshopComicSourceId
import java.io.File
import java.util.UUID

/**
 * Exercises the real scheduler against WorkManager's integration-test implementation.
 *
 * WorkManagerTestInitHelper uses an in-memory WorkDatabase. These tests validate scheduler
 * reconciliation and unique-work idempotency; they do not claim to simulate OS process death or
 * prove production WorkDatabase persistence across a device reboot.
 */
@RunWith(AndroidJUnit4::class)
class ComicOfflineBatchDownloadSchedulerInstrumentedTest {

    private lateinit var context: Context
    private lateinit var workManager: WorkManager
    private lateinit var scheduler: ComicOfflineBatchDownloadScheduler

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        workManager = WorkManager.getInstance(context)
        scheduler = ComicOfflineBatchDownloadScheduler(context, workManager)
    }

    @After
    fun tearDown() {
        WorkManagerTestInitHelper.closeWorkDatabase()
    }

    @Test
    fun reconciliationKeepsExistingEnqueuedRequestWithoutCreatingDuplicateWork() = runBlocking {
        val job = enqueueFixture()
        try {
            val recordedBefore = requireNotNull(scheduler.getJob(job.id)?.workRequestId)
            val before = scheduler.getWorkInfos(job.id)
            assertEquals(1, before.count { !it.state.isFinished })
            assertEquals(WorkInfo.State.ENQUEUED, before.single().state)

            scheduler.reconcilePendingJobs()

            val recordedAfter = scheduler.getJob(job.id)?.workRequestId
            val after = scheduler.getWorkInfos(job.id)
            assertEquals(recordedBefore, recordedAfter)
            assertEquals(1, after.count { !it.state.isFinished })
            assertEquals(recordedBefore, after.single().id.toString())
            assertEquals(WorkInfo.State.ENQUEUED, after.single().state)
        } finally {
            cleanup(job.id)
        }
    }

    @Test
    fun reconciliationRecreatesMissingWorkManagerRequestForDurableQueuedJob() = runBlocking {
        val job = createDurableQueuedFixture()
        try {
            assertEquals(emptyList<WorkInfo>(), scheduler.getWorkInfos(job.id))
            assertEquals(null, scheduler.getJob(job.id)?.workRequestId)

            scheduler.reconcilePendingJobs()

            val recovered = requireNotNull(scheduler.getJob(job.id))
            val infos = scheduler.getWorkInfos(job.id)
            assertNotNull(recovered.workRequestId)
            assertEquals(1, infos.count { !it.state.isFinished })
            assertEquals(recovered.workRequestId, infos.single().id.toString())
            assertEquals(WorkInfo.State.ENQUEUED, infos.single().state)
            assertEquals(ComicOfflineBatchJobState.QUEUED, recovered.state)
        } finally {
            cleanup(job.id)
        }
    }

    private suspend fun enqueueFixture(): ComicOfflineBatchJobRecord {
        val registrySourceId = UUID.randomUUID().toString()
        return scheduler.enqueue(
            registrySourceId = registrySourceId,
            sourceScope = sourceScope(registrySourceId),
            workUrl = WORK_URL,
            workTitle = "Scheduler recovery fixture",
            chapters = listOf(chapter(registrySourceId)),
        )
    }

    private fun createDurableQueuedFixture(): ComicOfflineBatchJobRecord {
        val registrySourceId = UUID.randomUUID().toString()
        return ComicOfflineBatchJobStore(jobRoot()).create(
            registrySourceId = registrySourceId,
            sourceScope = sourceScope(registrySourceId),
            workUrl = WORK_URL,
            workTitle = "Crash-window recovery fixture",
            chapters = listOf(chapter(registrySourceId)),
        )
    }

    private fun chapter(registrySourceId: String) = ComicChapter(
        sourceId = mangaWorkshopComicSourceId(registrySourceId),
        workUrl = WORK_URL,
        title = "Chapter 1",
        url = "https://reader.example/chapter/1",
        ordinal = 0,
    )

    private fun sourceScope(registrySourceId: String) =
        "$registrySourceId\n{\\"schemaVersion\\":1}\nhttps://cdn.example/"

    private fun jobRoot() = File(context.noBackupFilesDir, "comic-offline-jobs")

    private suspend fun cleanup(jobId: String) {
        runCatching { scheduler.cancel(jobId) }
        runCatching { scheduler.delete(jobId) }
        runCatching { ComicOfflineBatchJobStore(jobRoot()).delete(jobId) }
    }

    private companion object {
        const val WORK_URL = "https://reader.example/work/one"
    }
}
