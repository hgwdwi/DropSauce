package org.koitharu.kotatsu.stats.data

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.preference.PreferenceManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.koitharu.kotatsu.core.prefs.AppSettings
import org.koitharu.kotatsu.stats.domain.ReadingInterval
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ReadingStatsPrivacyInstrumentedTest {
    private fun fixture(block: (Context) -> Unit) {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val id = "rc15-test-" + UUID.randomUUID()
        val directory = File(base.cacheDir, id).apply { check(mkdirs()) }
        val isolated = object : ContextWrapper(base) {
            override fun getApplicationContext(): Context = this
            override fun getNoBackupFilesDir(): File = directory
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences =
                base.getSharedPreferences(id, mode)
        }
        try {
            block(isolated)
        } finally {
            base.getSharedPreferences(id, Context.MODE_PRIVATE).edit().clear().commit()
            directory.deleteRecursively()
        }
    }

    @Test fun onlineStoreRejectsDisabledIncognitoStaleAndInvalidEpochWrites() = fixture { context ->
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val store = OnlineReadingStore(context)
        val now = System.currentTimeMillis()
        val row = ReadingInterval(now - 5_000L, 2_000L)
        val token = store.generation()
        prefs.edit().putBoolean(AppSettings.KEY_STATS_ENABLED, false).commit()
        store.append(row, token)
        prefs.edit().putBoolean(AppSettings.KEY_STATS_ENABLED, true)
            .putBoolean(AppSettings.KEY_INCOGNITO_MODE, true).commit()
        store.append(row, token)
        prefs.edit().putBoolean(AppSettings.KEY_INCOGNITO_MODE, false).commit()
        store.append(row, token) { false }
        assertTrue(store.intervals(now - 10_000L, now).isEmpty())
        store.append(row, token)
        assertEquals(listOf(row), OnlineReadingStore(context).intervals(now - 10_000L, now))
        store.clear()
        store.append(row, token)
        assertTrue(store.intervals(now - 10_000L, now).isEmpty())
    }

    @Test fun goalPersistsAndClearDoesNotRemoveIt() = fixture { context ->
        runBlocking {
            val goal = ReadingGoalStore(context)
            assertEquals(0, goal.loadMinutes())
            assertTrue(goal.saveMinutes(600))
            assertEquals(600, ReadingGoalStore(context).loadMinutes())
            OnlineReadingStore(context).clear()
            assertEquals(600, goal.loadMinutes())
            assertTrue(goal.saveMinutes(0))
            assertEquals(0, goal.loadMinutes())
        }
    }

    @Test fun privacyChangeDuringTransactionRollsBackAndClearRejectsOldGeneration() = fixture { context ->
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        prefs.edit().putBoolean(AppSettings.KEY_STATS_ENABLED, true)
            .putBoolean(AppSettings.KEY_INCOGNITO_MODE, false).commit()
        val store = OnlineReadingStore(context)
        val now = System.currentTimeMillis()
        val row = ReadingInterval(now - 5_000L, 2_000L)
        val token = store.generation()
        var checks = 0
        store.append(row, token) {
            checks++
            checks == 1
        }
        assertEquals(2, checks)
        assertTrue(store.intervals(now - 10_000L, now).isEmpty())
        store.clear()
        store.append(row, token)
        assertTrue(store.intervals(now - 10_000L, now).isEmpty())
        store.append(row, store.generation())
        assertEquals(listOf(row), store.intervals(now - 10_000L, now))
    }
}
