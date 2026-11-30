package org.koitharu.kotatsu.local.ui

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.PendingIntentCompat
import androidx.core.content.ContextCompat
import coil3.ImageLoader
import coil3.request.ImageRequest
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.koitharu.kotatsu.local.data.importer.LocalImportPreflight
import org.koitharu.kotatsu.R
import org.koitharu.kotatsu.core.model.isNsfw
import org.koitharu.kotatsu.core.nav.AppRouter
import org.koitharu.kotatsu.core.ui.CoroutineIntentService
import org.koitharu.kotatsu.core.util.ext.checkNotificationPermission
import org.koitharu.kotatsu.core.util.ext.getDisplayMessage
import org.koitharu.kotatsu.core.util.ext.mangaSourceExtra
import org.koitharu.kotatsu.core.util.ext.powerManager
import org.koitharu.kotatsu.core.util.ext.printStackTraceDebug
import org.koitharu.kotatsu.core.util.ext.toBitmapOrNull
import org.koitharu.kotatsu.core.util.ext.toUriOrNull
import org.koitharu.kotatsu.core.util.ext.withPartialWakeLock
import org.koitharu.kotatsu.local.data.importer.SingleMangaImporter
import org.koitharu.kotatsu.local.data.input.TxtNovelEncoding
import org.koitharu.kotatsu.parsers.model.Manga
import org.koitharu.kotatsu.parsers.util.runCatchingCancellable
import javax.inject.Inject

@AndroidEntryPoint
class ImportService : CoroutineIntentService() {

	@Inject
	lateinit var importer: SingleMangaImporter

	@Inject
	lateinit var coil: ImageLoader

	private lateinit var notificationManager: NotificationManagerCompat

	override fun onCreate() {
		super.onCreate()
		notificationManager = NotificationManagerCompat.from(applicationContext)
	}

	override suspend fun IntentJobContext.processIntent(intent: Intent) {
		val batchUris = intent.getStringArrayListExtra(DATA_URIS)
		if (batchUris != null) {
			require(batchUris.size in 1..LocalImportPreflight.MAX_FILES)
			processBatch(batchUris.map { requireNotNull(it.toUriOrNull()) }.distinct(), intent.getStringExtra(TEXT_CHARSET))
			return
		}
		val uri = requireNotNull(intent.getStringExtra(DATA_URI)?.toUriOrNull()) { "No input uri" }
		val textCharset = TxtNovelEncoding.fromIntentValue(intent.getStringExtra(TEXT_CHARSET)).charsetOrNull()
		startForeground(this)
		powerManager.withPartialWakeLock(TAG) {
			var failedCount = 0
			val result = runCatchingCancellable {
				if (intent.getBooleanExtra(TEXT_FOLDER, false)) {
					val batch = importer.importTextFolder(uri, textCharset)
					failedCount = batch.failedCount
					batch.books.map { it.manga }
				} else {
					importer.import(uri, textCharset).map { it.manga }
				}
			}
			result.exceptionOrNull()?.printStackTraceDebug()
			if (applicationContext.checkNotificationPermission(CHANNEL_ID)) {
				val notification = buildNotification(startId, result, failedCount)
				notificationManager.notify(TAG, startId, notification)
			}
		}
	}

	@SuppressLint("InlinedApi")
	private suspend fun IntentJobContext.processBatch(uris: List<Uri>, charsetName: String?) {
		val charset = TxtNovelEncoding.fromIntentValue(charsetName).charsetOrNull()
		startForeground(this)
		val cancel = getCancelIntent()
		var imported = 0
		var reused = 0
		var failed = 0
		var stopped = false
		fun progress() {
			val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
				.setSmallIcon(R.drawable.general_notification)
				.setContentTitle(getString(R.string.importing_manga))
				.setContentText(getString(R.string.tsubaki_import_queue_progress,
					imported + reused + failed, uris.size))
				.setProgress(uris.size, imported + reused + failed, false)
				.setOngoing(true).setSilent(true).setOnlyAlertOnce(true)
			cancel?.let { notification.addAction(0, getString(android.R.string.cancel), it) }
			setForeground(FOREGROUND_NOTIFICATION_ID, notification.build(),
				ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
		}
		try {
			powerManager.withPartialWakeLock(TAG) {
				progress()
				for (uri in uris) {
					currentCoroutineContext().ensureActive()
					try {
						val result = importer.importWithReport(uri, charset)
						if (result.reused) reused++ else imported++
					} catch (e: CancellationException) {
						throw e
					} catch (e: Exception) {
						failed++
						e.printStackTraceDebug()
					}
					progress()
				}
			}
		} catch (e: CancellationException) {
			stopped = true
			throw e
		} finally {
			if (applicationContext.checkNotificationPermission(CHANNEL_ID)) {
				val summary = getString(R.string.tsubaki_import_queue_result, imported, reused, failed,
					uris.size - imported - reused - failed)
				val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
					.setSmallIcon(R.drawable.general_notification)
					.setContentTitle(getString(if (stopped) R.string.tsubaki_import_queue_stopped else R.string.import_completed))
					.setContentText(summary)
					.setStyle(NotificationCompat.BigTextStyle().bigText(summary))
					.setAutoCancel(true).setSilent(true)
					.build()
				notificationManager.notify(TAG, startId, notification)
			}
		}
	}

	override fun IntentJobContext.onError(error: Throwable) {
		if (applicationContext.checkNotificationPermission(CHANNEL_ID)) {
			val notification = runBlocking { buildNotification(startId, Result.failure(error)) }
			notificationManager.notify(TAG, startId, notification)
		}
	}

	@SuppressLint("InlinedApi")
	private fun startForeground(jobContext: IntentJobContext) {
		val title = applicationContext.getString(R.string.importing_manga)
		val channel = NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_DEFAULT)
			.setName(title)
			.setShowBadge(false)
			.setVibrationEnabled(false)
			.setSound(null, null)
			.setLightsEnabled(false)
			.build()
		notificationManager.createNotificationChannel(channel)

		val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
			.setContentTitle(title)
			.setPriority(NotificationCompat.PRIORITY_MIN)
			.setDefaults(0)
			.setSilent(true)
			.setOngoing(true)
			.setProgress(0, 0, true)
			.setSmallIcon(R.drawable.general_notification)
			.setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
			.setCategory(NotificationCompat.CATEGORY_PROGRESS)
			.build()

		jobContext.setForeground(
			FOREGROUND_NOTIFICATION_ID,
			notification,
			ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
		)
	}

	private suspend fun buildNotification(startId: Int, result: Result<List<Manga>>, failedCount: Int = 0): Notification {
		val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
			.setPriority(NotificationCompat.PRIORITY_DEFAULT)
			.setDefaults(0)
			.setSilent(true)
			.setAutoCancel(true)
		result.onSuccess { imported ->
			if (failedCount > 0) {
				notification.setContentTitle(applicationContext.getString(R.string.import_completed))
					.setContentText(applicationContext.getString(
						R.string.tsubaki_import_partial_result, imported.size, failedCount,
					))
					.setSmallIcon(R.drawable.general_notification)
				return@onSuccess
			}
			val manga = imported.singleOrNull()
			if (manga == null) {
				notification.setContentTitle(applicationContext.getString(R.string.import_completed))
					.setContentText(
						applicationContext.resources.getQuantityString(
							R.plurals.imported_titles,
							imported.size,
							imported.size,
						),
					)
					.setSmallIcon(R.drawable.general_notification)
				return@onSuccess
			}
			notification.setLargeIcon(
				coil.execute(
					ImageRequest.Builder(applicationContext)
						.data(manga.coverUrl)
						.mangaSourceExtra(manga.source)
						.build(),
				).toBitmapOrNull(),
			)
			notification.setSubText(manga.title)
			val intent = AppRouter.detailsIntent(applicationContext, manga)
			notification.setContentIntent(
				PendingIntentCompat.getActivity(
					applicationContext,
					manga.id.toInt(),
					intent,
					PendingIntent.FLAG_UPDATE_CURRENT,
					false,
				),
			).setVisibility(
				if (manga.isNsfw()) NotificationCompat.VISIBILITY_SECRET else NotificationCompat.VISIBILITY_PUBLIC,
			)
			notification.setContentTitle(applicationContext.getString(R.string.import_completed))
				.setContentText(applicationContext.getString(R.string.import_completed_hint))
				.setSmallIcon(R.drawable.general_notification)
			NotificationCompat.BigTextStyle(notification)
				.bigText(applicationContext.getString(R.string.import_completed_hint))
		}.onFailure { error ->
			notification.setContentTitle(applicationContext.getString(R.string.error_occurred))
				.setContentText(error.getDisplayMessage(applicationContext.resources))
				.setSmallIcon(R.drawable.general_notification)
		}
		return notification.build()
	}

	companion object {

		private const val DATA_URI = "uri"
		private const val DATA_URIS = "uris"
		private const val TEXT_FOLDER = "text_folder"
		private const val TEXT_CHARSET = "text_charset"
		private const val TAG = "import"
		private const val CHANNEL_ID = "importing"
		private const val FOREGROUND_NOTIFICATION_ID = 37

		fun start(
			context: Context,
			uris: Collection<Uri>,
			textFolder: Boolean = false,
			textCharsetName: String? = null,
			reviewedFiles: Boolean = false,
		): Boolean = try {
			require(uris.isNotEmpty())
			if (reviewedFiles && !textFolder) {
				require(uris.size <= LocalImportPreflight.MAX_FILES)
				val intent = Intent(context, ImportService::class.java)
				intent.putStringArrayListExtra(DATA_URIS, ArrayList(uris.distinct().map { it.toString() }))
				intent.putExtra(TEXT_CHARSET, textCharsetName)
				ContextCompat.startForegroundService(context, intent)
			} else for (uri in uris) {
				val intent = Intent(context, ImportService::class.java)
				intent.putExtra(DATA_URI, uri.toString())
				intent.putExtra(TEXT_FOLDER, textFolder)
				intent.putExtra(TEXT_CHARSET, textCharsetName)
				ContextCompat.startForegroundService(context, intent)
			}
			true
		} catch (e: Exception) {
			e.printStackTraceDebug()
			false
		}
	}
}
