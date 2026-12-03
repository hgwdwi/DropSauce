package org.koitharu.kotatsu.comic.source.cache

import android.app.Notification
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.koitharu.kotatsu.R
import org.koitharu.kotatsu.comic.source.ComicChapter
import org.koitharu.kotatsu.comic.source.ComicPageContentLoader
import org.koitharu.kotatsu.comic.source.mangaWorkshopComicSourceId
import org.koitharu.kotatsu.comic.source.ComicSourceRegistry
import org.koitharu.kotatsu.core.prefs.AppSettings
import org.koitharu.kotatsu.legado.MangaWorkshopOnline
import org.koitharu.kotatsu.legado.MangaWorkshopRegistry
import java.io.File
import java.util.UUID

@HiltWorker
internal class ComicOfflineBatchDownloadWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val comicSourceRegistry: ComicSourceRegistry,
    private val settings: AppSettings,
    private val workManager: WorkManager,
) : CoroutineWorker(appContext, params) {

    private val notificationManager = NotificationManagerCompat.from(appContext)
    private val jobStore = ComicOfflineBatchJobStore(
        File(appContext.noBackupFilesDir, JOB_DIRECTORY),
    )
    private val chapterStore = ComicOfflineChapterStore(
        File(appContext.filesDir, CHAPTER_DIRECTORY),
    )

    override suspend fun doWork(): Result {
        val jobId = inputData.getString(ComicOfflineBatchDownloadScheduler.KEY_JOB_ID)
            ?: return Result.failure()
        val job = try {
            withContext(Dispatchers.IO) { jobStore.get(jobId) }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return Result.failure()
        } ?: return Result.failure()

        if (runCatching { UUID.fromString(jobId) }.isFailure) return Result.failure()
        when (job.state) {
            ComicOfflineBatchJobState.SUCCEEDED -> return Result.success()
            ComicOfflineBatchJobState.PARTIAL_FAILURE,
            ComicOfflineBatchJobState.CANCELLED,
            ComicOfflineBatchJobState.FAILED -> return Result.failure()
            ComicOfflineBatchJobState.QUEUED,
            ComicOfflineBatchJobState.RUNNING -> Unit
        }
        try {
            setForeground(createForegroundInfo(job, null))
            withContext(Dispatchers.IO) { jobStore.markRunning(jobId) }

            val registry = MangaWorkshopRegistry(
                File(applicationContext.noBackupFilesDir, SOURCE_DIRECTORY),
            )
            val entry = withContext(Dispatchers.IO) {
                registry.list().singleOrNull { it.id == job.registrySourceId }
                    ?: throw ComicOfflineBatchSourceChangedException()
            }
            suspend fun ensureSourceCurrent() {
                withContext(Dispatchers.IO) {
                    try {
                        registry.requireEnabled(entry)
                    } catch (_: IllegalArgumentException) {
                        throw ComicOfflineBatchSourceChangedException()
                    }
                }
            }
            ensureSourceCurrent()

            val sourceScope = "${entry.id}\n${entry.raw}\n${entry.cdn}"
            withContext(Dispatchers.IO) {
                jobStore.requireSourceScopeMatches(jobId, sourceScope)
            }

            val engine = comicSourceRegistry.createEngine {
                !settings.isNsfwContentDisabled && !settings.isIncognitoModeEnabled(false)
            }
            val sourceId = mangaWorkshopComicSourceId(entry.id)
            check(engine.sources().any { it.id == sourceId && it.enabled }) {
                "Comic source is disabled by current content or privacy settings"
            }
            val pageLoader = ComicPageContentLoader(engine)
            val chapters = job.chapters.map { chapter ->
                ComicChapter(
                    sourceId = sourceId,
                    workUrl = job.workUrl,
                    title = chapter.title,
                    url = chapter.url,
                    ordinal = chapter.ordinal,
                )
            }

            var lastUiUpdate = 0L
            var lastCompletedChapters = -1
            var lastCurrentChapterTitle: String? = null
            val result = ComicOfflineBatchDownloadCoordinator(chapterStore).downloadChapters(
                chapters = chapters,
                workTitle = job.workTitle,
                sourceScope = sourceScope,
                loadPages = { chapter ->
                    ensureSourceCurrent()
                    engine.pages(chapter)
                },
                ensurePage = { page, pageCount, protectedChapterIds ->
                    ensureSourceCurrent()
                    val content = requireNotNull(pageLoader.load(page)) {
                        "Comic source cannot provide a validated page response"
                    }
                    val asset = MangaWorkshopOnline.readComicPageAsset(content)
                    ensureSourceCurrent()
                    withContext(Dispatchers.IO) {
                        chapterStore.putPage(
                            page = page,
                            pageCount = pageCount,
                            sourceScope = sourceScope,
                            mime = asset.mime,
                            bytes = asset.bytes,
                            protectedChapterIds = protectedChapterIds,
                        )
                    }
                },
                onProgress = { progress ->
                    val now = SystemClock.elapsedRealtime()
                    val chapterChanged = progress.completedChapters != lastCompletedChapters
                    val titleChanged = progress.currentChapterTitle != lastCurrentChapterTitle
                    val shouldPublish = now - lastUiUpdate >= PROGRESS_UPDATE_INTERVAL_MS ||
                        chapterChanged || titleChanged
                    if (shouldPublish) {
                        withContext(Dispatchers.IO) {
                            jobStore.updateProgress(jobId, progress)
                        }
                        setProgress(progress.toWorkData())
                        setForeground(createForegroundInfo(job, progress))
                        lastUiUpdate = now
                        lastCompletedChapters = progress.completedChapters
                        lastCurrentChapterTitle = progress.currentChapterTitle
                    }
                },
            )

            withContext(Dispatchers.IO) { jobStore.markCompleted(jobId, result) }
            setProgress(result.toWorkData())
            return if (result.isComplete) Result.success() else Result.failure()
        } catch (error: CancellationException) {
            // WorkManager also cancels the coroutine when constraints become unmet or the
            // process is being stopped for rescheduling. Do not persist CANCELLED here:
            // the scheduler reconciles the final WorkInfo state and distinguishes a user
            // cancellation from a system pause/retry.
            throw error
        } catch (error: Exception) {
            withContext(NonCancellable + Dispatchers.IO) {
                runCatching { jobStore.markFailed(jobId, error.javaClass.simpleName) }
            }
            return Result.failure()
        } finally {
            withContext(NonCancellable) {
                notificationManager.cancel(id.hashCode())
            }
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val job = inputData.getString(ComicOfflineBatchDownloadScheduler.KEY_JOB_ID)?.let { id ->
            withContext(Dispatchers.IO) {
                try {
                    jobStore.get(id)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    null
                }
            }
        }
        return createForegroundInfo(job, null)
    }

    private fun createForegroundInfo(
        job: ComicOfflineBatchJobRecord?,
        progress: ComicOfflineBatchDownloadProgress?,
    ): ForegroundInfo {
        notificationManager.createNotificationChannel(
            NotificationChannelCompat.Builder(
                CHANNEL_ID,
                NotificationManagerCompat.IMPORTANCE_LOW,
            )
                .setName(applicationContext.getString(R.string.downloads))
                .setVibrationEnabled(false)
                .setLightsEnabled(false)
                .setSound(null, null)
                .setShowBadge(false)
                .build(),
        )
        val notification = createNotification(job, progress)
        val notificationId = id.hashCode()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                notificationId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    private fun createNotification(
        job: ComicOfflineBatchJobRecord?,
        progress: ComicOfflineBatchDownloadProgress?,
    ): Notification {
        val progressSummary = progress?.let {
            applicationContext.getString(
                R.string.rc43n_job_progress,
                it.completedChapters,
                it.totalChapters,
                it.downloadedPages,
                it.totalPages,
                it.downloadedBytes / (1024f * 1024f),
            )
        }
        val currentChapter = progress?.currentChapterTitle?.let {
            applicationContext.getString(R.string.rc43n_current_chapter, it)
        }
        val builder = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setContentTitle(job?.workTitle ?: applicationContext.getString(R.string.downloads))
            .setContentText(
                currentChapter ?: progressSummary
                    ?: applicationContext.getString(R.string.preparing_),
            )
            .setSmallIcon(R.drawable.general_notification)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setOngoing(true)
            .setAutoCancel(false)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                applicationContext.getString(android.R.string.cancel),
                workManager.createCancelPendingIntent(id),
            )
        if (progressSummary != null) {
            val expandedText = listOfNotNull(progressSummary, currentChapter)
                .joinToString(separator = "\n")
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(expandedText))
        }
        if (progress == null || progress.totalPages <= 0) {
            builder.setProgress(0, 0, true)
        } else {
            builder.setProgress(
                progress.totalPages,
                progress.downloadedPages.coerceIn(0, progress.totalPages),
                false,
            )
        }
        return builder.build()
    }

    private fun ComicOfflineBatchDownloadProgress.toWorkData() =
        androidx.work.Data.Builder()
            .putInt(KEY_COMPLETED_CHAPTERS, completedChapters)
            .putInt(KEY_TOTAL_CHAPTERS, totalChapters)
            .putInt(KEY_DOWNLOADED_PAGES, downloadedPages)
            .putInt(KEY_TOTAL_PAGES, totalPages)
            .putLong(KEY_DOWNLOADED_BYTES, downloadedBytes)
            .putInt(KEY_FAILED_CHAPTERS, failedChapters)
            .putString(KEY_CURRENT_CHAPTER, currentChapterTitle)
            .build()

    private fun ComicOfflineBatchDownloadResult.toWorkData() =
        androidx.work.Data.Builder()
            .putInt(KEY_COMPLETED_CHAPTERS, completedChapters)
            .putInt(KEY_TOTAL_CHAPTERS, totalChapters)
            .putInt(KEY_DOWNLOADED_PAGES, downloadedPages)
            .putInt(KEY_TOTAL_PAGES, totalPages)
            .putLong(KEY_DOWNLOADED_BYTES, downloadedBytes)
            .putInt(KEY_FAILED_CHAPTERS, failures.size)
            .build()

    private companion object {
        const val CHANNEL_ID = "comic_offline_batch"
        const val JOB_DIRECTORY = "comic-offline-jobs"
        const val SOURCE_DIRECTORY = "manga-workshop"
        const val CHAPTER_DIRECTORY = "comic-offline"
        const val PROGRESS_UPDATE_INTERVAL_MS = 1_000L
        const val KEY_COMPLETED_CHAPTERS = "completed_chapters"
        const val KEY_TOTAL_CHAPTERS = "total_chapters"
        const val KEY_DOWNLOADED_PAGES = "downloaded_pages"
        const val KEY_TOTAL_PAGES = "total_pages"
        const val KEY_DOWNLOADED_BYTES = "downloaded_bytes"
        const val KEY_FAILED_CHAPTERS = "failed_chapters"
        const val KEY_CURRENT_CHAPTER = "current_chapter"
    }
}
