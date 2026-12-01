package org.koitharu.kotatsu.stats.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.preference.PreferenceManager
import org.koitharu.kotatsu.core.prefs.AppSettings
import org.koitharu.kotatsu.stats.domain.ReadingInterval
import java.io.File

/**
 * Anonymous online reader intervals. No URLs, titles, identifiers or chapter content.
 * Call disk operations on IO. The no-backup directory excludes this store from platform backup.
 */
internal class OnlineReadingStore(context: Context) {
    private val app = context.applicationContext
    private val preferences = PreferenceManager.getDefaultSharedPreferences(app)
    private val file = File(app.noBackupFilesDir, "online_reading_stats_v1.db")

    fun isAllowed(): Boolean = runCatching {
        preferences.getBoolean(AppSettings.KEY_STATS_ENABLED, true) &&
            !preferences.getBoolean(AppSettings.KEY_INCOGNITO_MODE, false)
    }.getOrDefault(false)

    fun generation(): Long = synchronized(lock) { generation }

    fun append(interval: ReadingInterval, expectedGeneration: Long, privacyValid: () -> Boolean = { true }): Unit = synchronized(lock) {
        if (expectedGeneration != generation || !isAllowed() || !privacyValid()) return@synchronized
        if (interval.startMillis < 0 || interval.durationMillis !in 1_000L..90_000L) return@synchronized
        open().use { db ->
            db.beginTransaction()
            try {
                db.execSQL("INSERT INTO intervals(start_ms, duration_ms) VALUES (?, ?)",
                    arrayOf<Any>(interval.startMillis, interval.durationMillis))
                db.execSQL("DELETE FROM intervals WHERE start_ms < ?",
                    arrayOf<Any>(System.currentTimeMillis() - RETENTION_MS))
                db.execSQL("DELETE FROM intervals WHERE id IN (SELECT id FROM intervals ORDER BY start_ms DESC, id DESC LIMIT -1 OFFSET $MAX_ROWS)")
                if (isAllowed() && privacyValid()) db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    /** Bounded retention makes this snapshot finite; only the requested window is loaded. */
    fun intervals(from: Long, until: Long): List<ReadingInterval> = synchronized(lock) {
        if (!file.exists() || until <= from) return@synchronized emptyList()
        open().use { db ->
            db.rawQuery(
                "SELECT start_ms, duration_ms FROM intervals WHERE start_ms < ? AND start_ms >= ? AND (start_ms >= ? OR duration_ms > ? - start_ms) ORDER BY start_ms, id",
                arrayOf(until.toString(), (from - 90_000L).coerceAtLeast(0L).toString(), from.toString(), from.toString()),
            ).use { cursor ->
                buildList {
                    while (cursor.moveToNext()) add(ReadingInterval(cursor.getLong(0), cursor.getLong(1)))
                }
            }
        }
    }

    /** Invalidate in-flight segments before clearing so they cannot restore deleted records. */
    fun clear(): Unit = synchronized(lock) {
        generation++
        if (file.exists()) open().use { it.delete("intervals", null, null) }
    }

    private fun open(): SQLiteDatabase =
        SQLiteDatabase.openOrCreateDatabase(file, null).also { db ->
            try {
                db.execSQL("CREATE TABLE IF NOT EXISTS intervals (id INTEGER PRIMARY KEY, start_ms INTEGER NOT NULL, duration_ms INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS intervals_start ON intervals(start_ms, id)")
            } catch (error: Exception) {
                db.close()
                throw error
            }
        }

    private companion object {
        val lock = Any()
        var generation = 0L
        const val MAX_ROWS = 200_000
        const val RETENTION_MS = 366L * 24 * 60 * 60 * 1000
    }
}
