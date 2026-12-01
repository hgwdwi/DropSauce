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
    val letterSpacingTenths: Int = 0,
    val justify: Boolean = false,
    val wallpaperPercent: Int = 8,
    val autoScrollSpeed: Int = OnlineAutoScroll.DEFAULT_SPEED,
    val paperTexture: Int = 0,
    val paragraphIndent: Int = 0,
    val columnWidth: Int = 0,
    val automaticTheme: Boolean = false,
    val breakMinutes: Int = 0,
) {
    enum class Font { DEFAULT, SERIF, SANS, MONOSPACE }
    enum class Theme { APP, PAPER, DARK, OLED, GREEN }
    enum class Preset { COMPACT, BALANCED, LARGE }

    /** Layout only: never overrides the selected theme or immersive behavior. */
    fun applyPreset(preset: Preset): OnlineNovelReaderPreferences = when (preset) {
        Preset.COMPACT -> copy(fontSize = 16, linePercent = 140, spacing = 2, margin = 12, letterSpacingTenths = 0, justify = false)
        Preset.BALANCED -> copy(fontSize = 18, linePercent = 160, spacing = 2, margin = 16, letterSpacingTenths = 0, justify = false)
        Preset.LARGE -> copy(fontSize = 24, linePercent = 180, spacing = 8, margin = 20, letterSpacingTenths = 2, justify = false)
    }.normalized()

    fun effectiveTheme(hour: Int): Theme = when {
        !automaticTheme -> theme
        hour !in 0..23 -> theme
        hour in 7 until 19 -> Theme.PAPER
        else -> Theme.DARK
    }

    fun normalized() = copy(
        fontSize = fontSize.coerceIn(12, 36),
        linePercent = linePercent.coerceIn(120, 220),
        spacing = spacing.coerceIn(0, 24),
        margin = margin.coerceIn(8, 40),
        letterSpacingTenths = letterSpacingTenths.coerceIn(0, 10),
        wallpaperPercent = wallpaperPercent.coerceIn(0, 15),
        autoScrollSpeed = OnlineAutoScroll.normalizeSpeed(autoScrollSpeed),
        paperTexture = PaperTexture.normalize(paperTexture),
        paragraphIndent = ReadingParagraphs.normalizeIndent(paragraphIndent),
        columnWidth = ReadingParagraphs.normalizeWidth(columnWidth),
        breakMinutes = ReadingBreakTimer.normalize(breakMinutes),
    )

    fun save(prefs: SharedPreferences, prefix: String = "") {
        val value = normalized()
        prefs.edit().putInt(prefix + "font_size", value.fontSize)
            .putInt(prefix + "line_percent", value.linePercent)
            .putInt(prefix + "paragraph_spacing", value.spacing)
            .putInt(prefix + "page_margin", value.margin)
            .putString(prefix + "font_family", value.font.name)
            .putString(prefix + "reading_theme", value.theme.name)
            .putBoolean(prefix + "immersive", value.immersive)
            .putInt(prefix + "letter_spacing_tenths", value.letterSpacingTenths)
            .putBoolean(prefix + "justify_text", value.justify)
            .putInt(prefix + "wallpaper_percent", value.wallpaperPercent)
            .putInt(prefix + "auto_scroll_speed", value.autoScrollSpeed)
            .putInt(prefix + "paper_texture", value.paperTexture)
            .putInt(prefix + "paragraph_indent", value.paragraphIndent)
            .putInt(prefix + "column_width", value.columnWidth)
            .putBoolean(prefix + "automatic_theme", value.automaticTheme)
            .putInt(prefix + "reading_break_minutes", value.breakMinutes).apply()
    }

    companion object {
        fun load(prefs: SharedPreferences, prefix: String = ""): OnlineNovelReaderPreferences {
            fun number(key: String, default: Int) = runCatching { prefs.getInt(prefix + key, default) }.getOrDefault(default)
            fun string(key: String) = runCatching { prefs.getString(prefix + key, null) }.getOrNull()
            return OnlineNovelReaderPreferences(
                fontSize = number("font_size", 18),
                linePercent = number("line_percent", 160),
                spacing = number("paragraph_spacing", 2),
                margin = number("page_margin", 16),
                font = Font.entries.firstOrNull { it.name == string("font_family") } ?: Font.DEFAULT,
                theme = Theme.entries.firstOrNull { it.name == string("reading_theme") } ?: Theme.APP,
                immersive = runCatching { prefs.getBoolean(prefix + "immersive", false) }.getOrDefault(false),
                letterSpacingTenths = number("letter_spacing_tenths", 0),
                justify = runCatching { prefs.getBoolean(prefix + "justify_text", false) }.getOrDefault(false),
                wallpaperPercent = number("wallpaper_percent", 8),
                autoScrollSpeed = number("auto_scroll_speed", OnlineAutoScroll.DEFAULT_SPEED),
                paperTexture = number("paper_texture", 0),
                paragraphIndent = number("paragraph_indent", 0),
                columnWidth = number("column_width", 0),
                automaticTheme = runCatching { prefs.getBoolean(prefix + "automatic_theme", false) }.getOrDefault(false),
                breakMinutes = number("reading_break_minutes", 0),
            ).normalized()
        }
    }
}
