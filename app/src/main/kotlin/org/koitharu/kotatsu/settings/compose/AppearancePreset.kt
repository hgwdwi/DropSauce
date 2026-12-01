package org.koitharu.kotatsu.settings.compose

import android.content.Context
import org.koitharu.kotatsu.R
import org.koitharu.kotatsu.core.prefs.AppSettings
import org.koitharu.kotatsu.core.prefs.ColorScheme
import org.koitharu.kotatsu.legado.OnlineNovelReaderPreferences
import org.koitharu.kotatsu.legado.OnlineShelfAppearance
import org.koitharu.kotatsu.local.ui.ShelfWallpaperPreferences

/** Built-in presets adjust settings, never replace imported images or custom font files. */
internal enum class AppearancePreset(
    val scheme: ColorScheme,
    val titleRes: Int,
    val descriptionRes: Int,
    val epubSize: Int,
    val onlineSize: Int,
    val lineHeight: Int,
    val spacing: Int,
    val margin: Int,
    val wallpaperOpacity: Int,
    val cardOpacity: Int,
) {
    WASHI(ColorScheme.RC21_WASHI, R.string.rc21_theme_washi, R.string.rc21_preset_washi, 110, 19, 180, 6, 20, 8, 96),
    MATCHA(ColorScheme.RC21_MATCHA, R.string.rc21_theme_matcha, R.string.rc21_preset_matcha, 105, 18, 170, 4, 18, 10, 92),
    INK(ColorScheme.RC21_INK, R.string.rc21_theme_ink, R.string.rc21_preset_ink, 100, 18, 160, 2, 16, 5, 100);

    fun online(previous: OnlineNovelReaderPreferences): OnlineNovelReaderPreferences = previous.copy(
        fontSize = onlineSize, linePercent = lineHeight, spacing = spacing, margin = margin,
        theme = OnlineNovelReaderPreferences.Theme.APP, wallpaperPercent = wallpaperOpacity,
    ).normalized()

    fun shelf() = OnlineShelfAppearance(wallpaperOpacity, cardOpacity).normalized()

    /** Call after user confirmation from appearance settings. Color change last, since it recreates activities. */
    fun apply(context: Context, settings: AppSettings, includeReading: Boolean) {
        if (includeReading) {
            val app = context.applicationContext
            val prefs = app.getSharedPreferences("legado_online_reader_settings", Context.MODE_PRIVATE)
            online(OnlineNovelReaderPreferences.load(prefs)).save(prefs)
            shelf().save(app)
            ShelfWallpaperPreferences.save(app, wallpaperOpacity)
            settings.applyEpubTypography(epubSize, lineHeight, spacing, margin, settings.epubLetterSpacing)
            settings.epubTheme = "system"
            settings.epubWallpaperOpacity = wallpaperOpacity
        }
        settings.setColorScheme(scheme)
    }
}
