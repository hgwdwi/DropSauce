package org.koitharu.kotatsu.legado

import android.content.SharedPreferences

/** Global online-reader preferences. Invalid persisted values are normalized. */
internal data class OnlineNovelReaderPreferences(
    val fontSize: Int = 18,
    val linePercent: Int = 160,
    val spacing: Int = 2,
    val margin: Int = 16,
    val font: Font = Font.DEFAULT,
    val theme: Theme = Theme.APP,
    val immersive: Boolean = false,
) {
    enum class Font { DEFAULT, SERIF, SANS, MONOSPACE }
    enum class Theme { APP, PAPER, DARK, OLED }

    fun normalized() = copy(
        fontSize = fontSize.coerceIn(12, 36),
        linePercent = linePercent.coerceIn(120, 220),
        spacing = spacing.coerceIn(0, 24),
        margin = margin.coerceIn(8, 40),
    )

    fun save(prefs: SharedPreferences) {
        val value = normalized()
        prefs.edit().putInt("font_size", value.fontSize)
            .putInt("line_percent", value.linePercent)
            .putInt("paragraph_spacing", value.spacing)
            .putInt("page_margin", value.margin)
            .putString("font_family", value.font.name)
            .putString("reading_theme", value.theme.name)
            .putBoolean("immersive", value.immersive).apply()
    }

    companion object {
        fun load(prefs: SharedPreferences): OnlineNovelReaderPreferences {
            fun number(key: String, default: Int) = runCatching { prefs.getInt(key, default) }.getOrDefault(default)
            fun string(key: String) = runCatching { prefs.getString(key, null) }.getOrNull()
            return OnlineNovelReaderPreferences(
                fontSize = number("font_size", 18),
                linePercent = number("line_percent", 160),
                spacing = number("paragraph_spacing", 2),
                margin = number("page_margin", 16),
                font = Font.entries.firstOrNull { it.name == string("font_family") } ?: Font.DEFAULT,
                theme = Theme.entries.firstOrNull { it.name == string("reading_theme") } ?: Theme.APP,
                immersive = runCatching { prefs.getBoolean("immersive", false) }.getOrDefault(false),
            ).normalized()
        }
    }
}
