package org.koitharu.kotatsu.stats.data

import android.content.Context
import android.util.AtomicFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Device-local goal excluded from native archives and Android Auto Backup. */
internal class ReadingGoalStore(context: Context) {
    private val file = AtomicFile(File(context.applicationContext.noBackupFilesDir, "reading_goal_v1"))

    fun loadMinutes(): Int = synchronized(lock) {
        runCatching {
            file.openRead().use { stream ->
                val bytes = ByteArray(4)
                val count = stream.read(bytes)
                if (count !in 1..3 || stream.read() != -1) 0
                else String(bytes, 0, count, Charsets.US_ASCII).toIntOrNull()?.takeIf { it in 0..600 } ?: 0
            }
        }.getOrDefault(0)
    }

    suspend fun saveMinutes(minutes: Int): Boolean = withContext(Dispatchers.IO) {
        require(minutes in 0..600)
        synchronized(lock) {
            val stream = try { file.startWrite() } catch (_: Exception) { return@synchronized false }
            try {
                stream.write(minutes.toString().toByteArray(Charsets.US_ASCII))
                file.finishWrite(stream)
                loadMinutes() == minutes
            } catch (_: Exception) {
                file.failWrite(stream)
                false
            }
        }
    }

    private companion object {
        val lock = Any()
    }
}
