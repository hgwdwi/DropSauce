package org.koitharu.kotatsu.backup.local.ui.backup

import android.annotation.SuppressLint
import android.app.Notification
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.widget.Toast
import androidx.annotation.CheckResult
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runInterruptible
import org.koitharu.kotatsu.backup.local.domain.BackupStaging
import org.koitharu.kotatsu.backup.local.domain.BackupPreflight
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koitharu.kotatsu.R
import org.koitharu.kotatsu.backup.local.data.LocalBackupRepository
import org.koitharu.kotatsu.backup.local.domain.BackupScope
import org.koitharu.kotatsu.backup.local.domain.BackupSection
import org.koitharu.kotatsu.backup.local.ui.BaseBackupRestoreService
import org.koitharu.kotatsu.core.nav.AppRouter
import org.koitharu.kotatsu.core.util.CompositeResult
import org.koitharu.kotatsu.core.util.ext.checkNotificationPermission
import org.koitharu.kotatsu.core.util.ext.powerManager
import org.koitharu.kotatsu.core.util.ext.printStackTraceDebug
import org.koitharu.kotatsu.core.util.ext.toUriOrNull
import org.koitharu.kotatsu.core.util.ext.withPartialWakeLock
import org.koitharu.kotatsu.core.util.progress.Progress
import java.io.FileNotFoundException
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import androidx.appcompat.R as appcompatR

@AndroidEntryPoint
@SuppressLint("InlinedApi")
class BackupService : BaseBackupRestoreService() {

	override val notificationTag = TAG
	override val isRestoreService = false

	@Inject
	lateinit var repository: LocalBackupRepository

	override suspend fun IntentJobContext.processIntent(intent: Intent) {
		setForeground(
			FOREGROUND_NOTIFICATION_ID,
			buildNotification(Progress.INDETERMINATE),
			ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
		)
		val destination = intent.getStringExtra(AppRouter.KEY_DATA)?.toUriOrNull()
			?: throw FileNotFoundException()
		val selected = intent.getStringArrayListExtra(EXTRA_SECTIONS)?.let(BackupScope::parse) ?: BackupScope.default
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
			val stage = BackupStaging.create(cacheDir, "write")
			try {
				withContext(Dispatchers.IO) {
					ZipOutputStream(BackupStaging.bounded(stage.outputStream())).use { output ->
						repository.createBackup(output, progress, selected)
					}
				}
				runInterruptible(Dispatchers.IO) {
					val review = BackupPreflight.inspect(stage, "")
					require(review.index != null && review.counts.keys == selected && review.unknownEntries == 0)
					// Destination providers are not necessarily transactional. Do not delete the
					// selected URI if an output stream fails or is interrupted.
					val output = contentResolver.openOutputStream(destination, "wt") ?: throw FileNotFoundException()
					output.use { out ->
						stage.inputStream().use { input ->
							val buffer = ByteArray(65536)
							while (true) {
								if (Thread.currentThread().isInterrupted) throw java.io.InterruptedIOException()
								val n = input.read(buffer)
								if (n < 0) break
								out.write(buffer, 0, n)
							}
						}
					}
				}
			} catch (e: CancellationException) {
				showResultNotification(null, CompositeResult.failure(java.io.IOException(getString(R.string.tsubaki_backup_write_interrupted))))
				throw e
			} finally {
				BackupStaging.release(stage)
				progressUpdateJob?.cancel()
			}
			progressUpdateJob?.join()
			contentResolver.notifyChange(destination, null)
			showResultNotification(destination, CompositeResult.success())
			withContext(Dispatchers.Main) {
				Toast.makeText(this@BackupService, R.string.backup_saved, Toast.LENGTH_SHORT).show()
			}
		}
	}

	private fun IntentJobContext.buildNotification(progress: Progress): Notification {
		return NotificationCompat.Builder(applicationContext, CHANNEL_ID)
			.setContentTitle(getString(R.string.creating_backup))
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
			.setSmallIcon(android.R.drawable.stat_sys_upload)
			.setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
			.setCategory(NotificationCompat.CATEGORY_PROGRESS)
			.addAction(
				appcompatR.drawable.abc_ic_clear_material,
				applicationContext.getString(android.R.string.cancel),
				getCancelIntent(),
			).build()
	}

	companion object {

		private const val TAG = "BACKUP"
		private const val EXTRA_SECTIONS = "backup_sections"
		private const val FOREGROUND_NOTIFICATION_ID = 33

		@CheckResult
		fun start(context: Context, uri: Uri, sections: Set<BackupSection> = BackupScope.default): Boolean = try {
			val intent = Intent(context, BackupService::class.java)
			intent.putExtra(AppRouter.KEY_DATA, uri.toString())
			intent.putStringArrayListExtra(EXTRA_SECTIONS, ArrayList(BackupScope.ordered(sections).filter { it != BackupSection.INDEX }.map { it.name }))
			ContextCompat.startForegroundService(context, intent)
			true
		} catch (e: Exception) {
			e.printStackTraceDebug()
			false
		}
	}
}
