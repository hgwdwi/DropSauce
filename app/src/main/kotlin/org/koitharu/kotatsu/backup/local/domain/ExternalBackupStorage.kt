package org.koitharu.kotatsu.backup.local.domain

import android.content.Context
import android.net.Uri
import androidx.annotation.CheckResult
import androidx.documentfile.provider.DocumentFile
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import org.jetbrains.annotations.Blocking
import org.koitharu.kotatsu.core.prefs.AppSettings
import org.koitharu.kotatsu.core.util.ext.printStackTraceDebug
import org.koitharu.kotatsu.parsers.util.runCatchingCancellable
import java.io.File
import java.util.Date
import javax.inject.Inject

class ExternalBackupStorage @Inject constructor(
	@ApplicationContext private val context: Context,
	private val settings: AppSettings,
) {

	suspend fun list(): List<BackupFile> = runInterruptible(Dispatchers.IO) {
		getRootOrThrow().listFiles().mapNotNull { df ->
			val name = df.name ?: return@mapNotNull null
			if (!df.isFile || !df.canRead()) return@mapNotNull null
			val date = BackupUtils.parseBackupDateTime(name) ?: return@mapNotNull null
			BackupFile(uri = df.uri, name = name, dateTime = date)
		}.sortedDescending()
	}

	suspend fun listOrNull(): List<BackupFile>? = runCatchingCancellable {
		list()
	}.onFailure { e ->
		e.printStackTraceDebug()
	}.getOrNull()

	suspend fun put(file: File, name: String = file.name): Uri = runInterruptible(Dispatchers.IO) {
		val out = checkNotNull(
			getRootOrThrow().createFile(BackupUtils.MIME_TYPE, name),
		) { "Cannot create target backup file" }
		try {
			val output = checkNotNull(context.contentResolver.openOutputStream(out.uri, "wt"))
			output.use { sink ->
				file.inputStream().use { src ->
					val buffer = ByteArray(65536)
					while (true) {
						if (Thread.currentThread().isInterrupted) throw java.io.InterruptedIOException()
						val count = src.read(buffer)
						if (count < 0) break
						sink.write(buffer, 0, count)
					}
				}
			}
		} catch (e: Throwable) {
			// This URI was created by this operation, unlike a user-selected destination.
			runCatching { out.delete() }.onFailure { e.addSuppressed(it) }
			throw e
		}
		out.uri
	}

	@CheckResult
	suspend fun delete(victim: BackupFile): Boolean = runInterruptible(Dispatchers.IO) {
		val df = DocumentFile.fromSingleUri(context, victim.uri)
		df != null && df.delete()
	}

	suspend fun getLastBackupDate(): Date? = listOrNull()?.maxOfOrNull { it.dateTime }

	suspend fun trim(maxCount: Int): Boolean {
		if (maxCount == Int.MAX_VALUE) return false
		val list = listOrNull() ?: return false
		if (list.size <= maxCount) return false
		var result = false
		for (i in maxCount until list.size) {
			if (delete(list[i])) {
				result = true
			}
		}
		return result
	}

	@Blocking
	private fun getRootOrThrow(): DocumentFile {
		val uri = checkNotNull(settings.periodicalBackupDirectory) {
			"Backup directory is not specified"
		}
		val root = DocumentFile.fromTreeUri(context, uri)
		return checkNotNull(root) { "Cannot obtain DocumentFile from $uri" }
	}
}
