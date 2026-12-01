package org.koitharu.kotatsu.legado

import android.content.SharedPreferences

/** Bounded private profiles; only hashed book identities are used as preference prefixes. */
internal class BookReadingProfiles(private val prefs: SharedPreferences) {
    companion object {
        const val LIMIT = 128
        private val lock = Any()
    }

    private fun prefix(key: String): String {
        require(BookWallpaperKey.valid(key))
        return "$key/"
    }

    fun load(key: String): OnlineNovelReaderPreferences? = synchronized(lock) {
        val prefix = prefix(key)
        if (!prefs.contains(prefix + "font_size")) null
        else OnlineNovelReaderPreferences.load(prefs, prefix)
    }

    fun save(key: String, value: OnlineNovelReaderPreferences): Boolean = synchronized(lock) {
        val prefix = prefix(key)
        if (!prefs.contains(prefix + "font_size")) {
            val count = prefs.all.keys.count {
                it.endsWith("/font_size") && BookWallpaperKey.valid(it.substringBefore('/'))
            }
            if (count >= LIMIT) return@synchronized false
        }
        value.save(prefs, prefix)
        true
    }

    fun count(): Int = synchronized(lock) {
        prefs.all.keys.count { it.endsWith("/font_size") && BookWallpaperKey.valid(it.substringBefore('/')) }
    }

    /** This preference file is dedicated to online book profiles. */
    fun clearAll(): Boolean = synchronized(lock) { prefs.edit().clear().commit() }

    fun clear(key: String) = synchronized(lock) {
        val prefix = prefix(key)
        val editor = prefs.edit()
        prefs.all.keys.filter { it.startsWith(prefix) }.forEach { editor.remove(it) }
        editor.apply()
    }
}
