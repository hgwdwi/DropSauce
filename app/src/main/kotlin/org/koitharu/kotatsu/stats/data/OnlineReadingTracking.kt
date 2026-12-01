package org.koitharu.kotatsu.stats.data

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import androidx.preference.PreferenceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.koitharu.kotatsu.core.prefs.AppSettings
import org.koitharu.kotatsu.stats.domain.OnlineReadingTimer
import kotlin.coroutines.coroutineContext
import java.util.concurrent.atomic.AtomicLong

/** The caller owns the RESUMED lifecycle and content visibility. No background service. */
internal suspend fun trackOnlineReading(context: Context, visible: Flow<Boolean>) {
    val app = context.applicationContext
    val store = OnlineReadingStore(app)
    val privacyEpoch = AtomicLong()
    val allowed = callbackFlow {
        val prefs = PreferenceManager.getDefaultSharedPreferences(app)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == AppSettings.KEY_STATS_ENABLED || key == AppSettings.KEY_INCOGNITO_MODE) {
                privacyEpoch.incrementAndGet()
                trySend(store.isAllowed())
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        trySend(store.isAllowed())
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    combine(visible, allowed) { shown, enabled -> shown && enabled }
        .distinctUntilChanged()
        .collectLatest { enabled ->
            if (!enabled) return@collectLatest
            while (coroutineContext.isActive && store.isAllowed()) {
                val generation = withContext(Dispatchers.IO) { store.generation() }
                val epoch = privacyEpoch.get()
                if (!store.isAllowed()) break
                val timer = OnlineReadingTimer()
                timer.begin(System.currentTimeMillis(), SystemClock.elapsedRealtime())
                try {
                    delay(30_000L)
                } finally {
                    val interval = timer.finish(System.currentTimeMillis(), SystemClock.elapsedRealtime())
                    if (interval != null && store.isAllowed() && privacyEpoch.get() == epoch) {
                        withContext(NonCancellable + Dispatchers.IO) {
                            // Failure must not interrupt reading or expose source data.
                            runCatching { store.append(interval, generation) { privacyEpoch.get() == epoch } }
                        }
                    }
                }
            }
        }
}
