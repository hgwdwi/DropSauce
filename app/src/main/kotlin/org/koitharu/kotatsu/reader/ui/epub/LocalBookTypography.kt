package org.koitharu.kotatsu.reader.ui.epub

import android.content.SharedPreferences

/** Explicit snapshot of user typography, independent of global settings. */
internal data class LocalBookTypography(
    val fontSize: Int, val lineHeight: Int, val paragraphSpacing: Int,
    val horizontalPadding: Int, val letterSpacing: Int, val paragraphIndent: Int,
) {
    fun normalized() = LocalBookTypography(
        fontSize.coerceIn(50, 200), lineHeight.coerceIn(100, 240), paragraphSpacing.coerceIn(-32, 48),
        horizontalPadding.coerceIn(0, 64), letterSpacing.coerceIn(0, 10), paragraphIndent.coerceIn(0, 2),
    )
    fun encode(): String = listOf(fontSize, lineHeight, paragraphSpacing, horizontalPadding, letterSpacing, paragraphIndent).joinToString(",")
    companion object {
        fun decode(raw: String?): LocalBookTypography? {
            if (raw == null || raw.length > 64) return null
            val n = raw.split(",").map { it.toIntOrNull() ?: return null }
            if (n.size != 6) return null
            return LocalBookTypography(n[0], n[1], n[2], n[3], n[4], n[5]).normalized()
        }
    }
}

internal class LocalBookTypographyStore(private val prefs: SharedPreferences) {
    fun load(id: Long): LocalBookTypography? = synchronized(lock) {
        LocalBookTypography.decode(runCatching { prefs.getString("book_$id", null) }.getOrNull())
    }
    fun save(id: Long, value: LocalBookTypography): Boolean = synchronized(lock) {
        val key = "book_$id"
        if (!prefs.contains(key) && prefs.all.size >= 128) return@synchronized false
        prefs.edit().putString(key, value.normalized().encode()).apply()
        true
    }
    fun count(): Int = synchronized(lock) { prefs.all.size }
    fun clearAll(): Boolean = synchronized(lock) { prefs.edit().clear().commit() }
    fun clear(id: Long) = synchronized(lock) { prefs.edit().remove("book_$id").apply() }
    companion object { private val lock = Any() }
}
