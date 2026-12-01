package org.koitharu.kotatsu.stats.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Device-local preference; deliberately outside the native app-settings backup section. */
internal class ReadingGoalStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        "reading_goal_local_v1", Context.MODE_PRIVATE,
    )

    fun loadMinutes(): Int = runCatching { prefs.getInt(KEY, 0) }
        .getOrDefault(0).takeIf { it in 0..600 } ?: 0

    suspend fun saveMinutes(minutes: Int): Boolean = withContext(Dispatchers.IO) {
        require(minutes in 0..600)
        prefs.edit().putInt(KEY, minutes).commit()
    }

    private companion object {
        const val KEY = "daily_minutes"
    }
}
