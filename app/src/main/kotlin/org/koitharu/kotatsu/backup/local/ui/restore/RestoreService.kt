package org.koitharu.kotatsu.backup.local.ui.restore

import android.annotation.SuppressLint
import android.app.Notification
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import androidx.annotation.CheckResult
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
import org.koitharu.kotatsu.core.util.CompositeResult
import kotlinx.coroutines.runInterruptible
import org.koitharu.kotatsu.backup.local.domain.BackupPreflight
import org.koitharu.kotatsu.backup.local.domain.BackupStaging
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.koitharu.kotatsu.R
import org.koitharu.kotatsu.backup.local.data.LocalBackupRepository
import org.koitharu.kotatsu.backup.local.domain.BackupSection
import org.koitharu.kotatsu.backup.local.ui.BaseBackupRestoreService
import org.koitharu.kotatsu.core.nav.AppRouter
import org.koitharu.kotatsu.core.util.ext.checkNotificationPermission
import org.koitharu.kotatsu.core.util.ext.powerManager
import org.koitharu.kotatsu.core.util.ext.printStackTraceDebug
import org.koitharu.kotatsu.core.util.ext.toUriOrNull
import org.koitharu.kotatsu.core.util.ext.withPartialWakeLock
import org.koitharu.kotatsu.core.util.progress.Progress
import org.koitharu.kotatsu.kotatsumigration.domain.KotatsuMigrationUseCase
import org.koitharu.kotatsu.kotatsumigration.ui.KotatsuMigrationService
import java.io.FileNotFoundException
import java.util.EnumSet
import java.util.zip.ZipInputStream
import javax.inject.Inject
import androidx.appcompat.R as appcompatR

@AndroidEntryPoint
@SuppressLint("InlinedApi")
class RestoreService : BaseBackupRestoreService() {

	override val notificationTag = TAG
	override val isRestoreService = true

	@Inject
	lateinit var repository: LocalBackupRepository

	@Inject
	lateinit var migrationUseCase: KotatsuMigrationUseCase

	override suspend fun IntentJobContext.processIntent(intent: Intent) {
		setForeground(
			FOREGROUND_NOTIFICATION_ID,
			buildNotification(Progress.INDETERMINATE),
			ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
		)
		val source = intent.getStringExtra(AppRouter.KEY_DATA)?.toUriOrNull()
			?: throw FileNotFoundException()
		val sections = intent.getStringArrayExtra(AppRouter.KEY_ENTRIES)?.mapTo(
			EnumSet.noneOf(BackupSection::class.java),
		) { name -> BackupSection.valueOf(name) }.orEmpty()
		val expectedDigest = intent.getStringExtra(EXTRA_DIGEST)
		require(sections.isNotEmpty()) { "No sections selected" }
		applicationContext.powerManager.withPartialWakeLock(TAG) {
			val progress = MutableStateFlow(Progress.INDETERMINATE)
			val progressUpdateJob = if (applicationContext.checkNotificationPermission(CHANNEL_ID)) {
				launch {
					progress.collect {
						notificationManager.notify(FOREGROUND_NOTIFICATION_ID, buildNotification(it))
					}
				}
			} else {
				null
			}
			val stage = BackupStaging.create(cacheDir, "restore")
			var applying = false
			val result = try {
				runInterruptible(Dispatchers.IO) {
					val review = (contentResolver.openInputStream(source) ?: throw FileNotFoundException()).use {
						BackupPreflight.stageReviewed(it, stage, expectedDigest)
					}
					BackupPreflight.validateSelection(sections, review)
				}
				coroutineContext.ensureActive()
				applying = true
				ZipInputStream(stage.inputStream().buffered()).use { input ->
					repository.restoreBackup(input, sections, progress)
				}
			} catch (e: CancellationException) {
				showResultNotification(source, CompositeResult.failure(java.io.IOException(getString(
					if (applying) R.string.tsubaki_backup_restore_interrupted else R.string.tsubaki_backup_review_interrupted))))
				throw e
			} finally {
				BackupStaging.release(stage)
				progressUpdateJob?.cancel()
			}
			progressUpdateJob?.join()
			showResultNotification(source, result)
			// If the restored backup came from another Kotatsu fork (it carries built-in source
			// names this app doesn't have), auto-convert its library onto the matching Mihon
			// extensions. Own-app backups only have MIHON_ sources, so the scan is empty and this
			// no-ops. Manual trigger still lives in Backup & Restore settings.
			runCatching {
				if (result.isAllSuccess && migrationUseCase.scan().isNotEmpty()) {
					KotatsuMigrationService.start(applicationContext)
				}
			}.onFailure { it.printStackTraceDebug() }
		}
	}

	private fun IntentJobContext.buildNotification(progress: Progress): Notification {
		return NotificationCompat.Builder(applicationContext, CHANNEL_ID)
			.setContentTitle(getString(R.string.restoring_backup))
			.setPriority(NotificationCompat.PRIORITY_DEFAULT)
			.setDefaults(0)
			.setSilent(true)
			.setOngoing(true)
			.setProgress(
				progress.total.coerceAtLeast(0),
				progress.progress.coerceAtLeast(0),
				progress.isIndeterminate,
			)
			.setContentText(
				if (progress.isIndeterminate) {
					getString(R.string.processing_)
				} else {
					getString(R.string.fraction_pattern, progress.progress, progress.total)
				},
			)
			.setSmallIcon(android.R.drawable.stat_sys_download)
			.setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
			.setCategory(NotificationCompat.CATEGORY_PROGRESS)
			.addAction(
				appcompatR.drawable.abc_ic_clear_material,
				applicationContext.getString(android.R.string.cancel),
				getCancelIntent(),
			).build()
	}

	companion object {

		private const val TAG = "RESTORE"
		private const val EXTRA_DIGEST = "review_sha256"
		private const val FOREGROUND_NOTIFICATION_ID = 39

		@CheckResult
		fun start(context: Context, uri: Uri, sections: Set<BackupSection>, reviewedDigest: String? = null): Boolean = try {
			require(sections.isNotEmpty())
			val intent = Intent(context, RestoreService::class.java)
			intent.putExtra(AppRouter.KEY_DATA, uri.toString())
			intent.putExtra(AppRouter.KEY_ENTRIES, sections.map { it.name }.toTypedArray())
			intent.putExtra(EXTRA_DIGEST, reviewedDigest)
			ContextCompat.startForegroundService(context, intent)
			true
		} catch (e: Exception) {
			e.printStackTraceDebug()
			false
		}
	}
}
