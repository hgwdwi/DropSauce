package org.koitharu.kotatsu.comic.source.cache

import android.content.Context
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.await
import dagger.Reusable
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.withContext
import org.koitharu.kotatsu.comic.source.ComicChapter
import java.io.File
import java.util.UUID
import javax.inject.Inject

/**
 * Creates unique WorkManager requests for durable comic batches. WorkManager input contains only
 * the opaque job UUID; queue data and source fingerprints live in [ComicOfflineBatchJobStore].
 */
@Reusable
class ComicOfflineBatchDownloadScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val workManager: WorkManager,
) {

    private val jobStore by lazy {
        ComicOfflineBatchJobStore(File(context.noBackupFilesDir, JOB_DIRECTORY))
    }

    internal suspend fun enqueue(
        registrySourceId: String,
        sourceScope: String,
        workUrl: String,
        workTitle: String,
        chapters: List<ComicChapter>,
    ): ComicOfflineBatchJobRecord {
        val job = withContext(Dispatchers.IO) {
            jobStore.create(registrySourceId, sourceScope, workUrl, workTitle, chapters)
        }
        val request = createRequest(job.id)
        withContext(Dispatchers.IO) {
            jobStore.setWorkRequestId(job.id, request.id.toString())
        }
        try {
            workManager.enqueueUniqueWork(
                uniqueWorkName(job.id),
                ExistingWorkPolicy.KEEP,
                request,
            ).await()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            withContext(Dispatchers.IO) {
                runCatching { jobStore.markFailed(job.id, error.javaClass.simpleName) }
            }
            throw error
        }
        persistEffectiveRequestId(job.id, uniqueWorkName(job.id), request.id)
        return job
    }

    suspend fun retry(id: String) {
        UUID.fromString(id)
        val name = uniqueWorkName(id)
        val existing = workManager.getWorkInfosForUniqueWork(name).await()
        require(existing.all { it.state.isFinished }) {
            "Comic download job is still active"
        }
        withContext(Dispatchers.IO) { jobStore.prepareRetry(id) }
        val request = createRequest(id)
        withContext(Dispatchers.IO) {
            jobStore.setWorkRequestId(id, request.id.toString())
        }
        workManager.enqueueUniqueWork(
            name,
            ExistingWorkPolicy.REPLACE,
            request,
        ).await()
        persistEffectiveRequestId(id, name, request.id)
    }

    suspend fun cancel(id: String) {
        UUID.fromString(id)
        val name = uniqueWorkName(id)
        workManager.cancelUniqueWork(name).await()
        val infos = workManager.getWorkInfosForUniqueWork(name).await()
        val hasNoActiveWork = infos.none { !it.state.isFinished }
        if (hasNoActiveWork) {
            withContext(Dispatchers.IO) {
                runCatching {
                    val job = jobStore.get(id)
                    if (job?.state == ComicOfflineBatchJobState.QUEUED ||
                        job?.state == ComicOfflineBatchJobState.RUNNING) {
                        jobStore.markCancelled(id)
                    }
                }
            }
        }
    }

    suspend fun delete(id: String) {
        UUID.fromString(id)
        val existing = workManager.getWorkInfosForUniqueWork(uniqueWorkName(id)).await()
        require(existing.all { it.state.isFinished }) { "Stop the comic download before removing its history" }
        withContext(Dispatchers.IO) { jobStore.delete(id) }
    }

    /**
     * Repairs the small crash window between writing a QUEUED job record and enqueuing WorkManager,
     * and resumes RUNNING records whose WorkManager request is no longer active.
     */
    suspend fun reconcilePendingJobs() {
        val jobs = withContext(Dispatchers.IO) { jobStore.list() }
        for (job in jobs) {
            if (job.state != ComicOfflineBatchJobState.QUEUED &&
                job.state != ComicOfflineBatchJobState.RUNNING) {
                continue
            }
            val name = uniqueWorkName(job.id)
            val infos = workManager.getWorkInfosForUniqueWork(name).await()
            val decision = decideComicOfflineBatchRecovery(
                recordedRequestId = job.workRequestId,
                workInfos = infos.map { info ->
                    ComicOfflineBatchWorkSnapshot(
                        id = info.id.toString(),
                        state = info.state,
                    )
                },
            )
            when (decision) {
                is ComicOfflineBatchRecoveryDecision.KeepActiveRequest -> {
                    if (job.workRequestId != decision.requestId) {
                        withContext(Dispatchers.IO) {
                            runCatching {
                                jobStore.setWorkRequestId(job.id, decision.requestId)
                            }
                        }
                    }
                }
                ComicOfflineBatchRecoveryDecision.MarkCancelled -> withContext(Dispatchers.IO) {
                    runCatching { jobStore.markCancelled(job.id) }
                }
                ComicOfflineBatchRecoveryDecision.MarkFailed -> withContext(Dispatchers.IO) {
                    runCatching { jobStore.markFailed(job.id, "WorkerStateMismatch") }
                }
                ComicOfflineBatchRecoveryDecision.EnqueueReplacement -> {
                    val request = createRequest(job.id)
                    withContext(Dispatchers.IO) {
                        jobStore.setWorkRequestId(job.id, request.id.toString())
                    }
                    workManager.enqueueUniqueWork(
                        name,
                        ExistingWorkPolicy.KEEP,
                        request,
                    ).await()
                    persistEffectiveRequestId(job.id, name, request.id)
                }
            }
        }
    }

    internal suspend fun getJob(id: String): ComicOfflineBatchJobRecord? =
        withContext(Dispatchers.IO) { jobStore.get(id) }

    internal suspend fun listJobs(): List<ComicOfflineBatchJobRecord> =
        withContext(Dispatchers.IO) { jobStore.list() }

    fun observeWorkInfos(): Flow<List<WorkInfo>> =
        workManager.getWorkInfosByTagFlow(WORK_TAG)

    suspend fun getWorkInfos(id: String): List<WorkInfo> {
        UUID.fromString(id)
        return workManager.getWorkInfosForUniqueWork(uniqueWorkName(id)).await()
    }

    private suspend fun persistEffectiveRequestId(
        jobId: String,
        uniqueWorkName: String,
        requestedId: UUID,
    ) {
        val infos = workManager.getWorkInfosForUniqueWork(uniqueWorkName).await()
        val effectiveId = infos.firstOrNull { !it.state.isFinished }?.id
            ?: infos.firstOrNull { it.id == requestedId }?.id
            ?: requestedId
        withContext(Dispatchers.IO) {
            jobStore.setWorkRequestId(jobId, effectiveId.toString())
        }
    }

    private fun createRequest(jobId: String) =
        OneTimeWorkRequestBuilder<ComicOfflineBatchDownloadWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.UNMETERED)
                    .setRequiresStorageNotLow(true)
                    .build(),
            )
            .setInputData(Data.Builder().putString(KEY_JOB_ID, jobId).build())
            .addTag(WORK_TAG)
            .addTag(jobTag(jobId))
            .build()

    private fun uniqueWorkName(id: String) = "$WORK_TAG:$id"
    private fun jobTag(id: String) = "$WORK_TAG:$id"

    companion object {
        internal const val KEY_JOB_ID = "comic_offline_batch_job_id"
        internal const val WORK_TAG = "comic_offline_batch"
        private const val JOB_DIRECTORY = "comic-offline-jobs"
    }
}
