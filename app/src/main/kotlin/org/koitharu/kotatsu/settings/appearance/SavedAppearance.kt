package org.koitharu.kotatsu.settings.appearance

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.koitharu.kotatsu.core.prefs.AppSettings
import org.koitharu.kotatsu.core.prefs.ColorScheme
import org.koitharu.kotatsu.legado.OnlineNovelReaderPreferences
import org.koitharu.kotatsu.legado.OnlineShelfAppearance
import org.koitharu.kotatsu.local.ui.ShelfWallpaperPreferences

/** A local snapshot of supported appearance settings, not image or font file contents. */
@Serializable
internal data class SavedAppearance(
    val name: String,
    val scheme: String,
    val nightMode: Int,
    val amoled: Boolean,
    val onlineFontSize: Int,
    val onlineLine: Int,
    val onlineSpacing: Int,
    val onlineMargin: Int,
    val onlineTheme: String,
    val onlineWallpaper: Int,
    val epubFontSize: Int,
    val epubLine: Int,
    val epubSpacing: Int,
    val epubMargin: Int,
    val epubTheme: String,
    val epubWallpaper: Int,
    val shelfWallpaper: Int,
    val onlineShelfWallpaper: Int,
    val cardOpacity: Int,
) {
    fun validated(): Boolean =
        name.isNotBlank() && name.length <= 40 && name == name.trim() &&
            name.none { it.isISOControl() } &&
            ColorScheme.entries.any { it.name == scheme } &&
            nightMode in setOf(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
                AppCompatDelegate.MODE_NIGHT_NO, AppCompatDelegate.MODE_NIGHT_YES,
                AppCompatDelegate.MODE_NIGHT_AUTO_BATTERY, AppCompatDelegate.MODE_NIGHT_AUTO_TIME) &&
            onlineFontSize in 12..36 && onlineLine in 120..220 && onlineSpacing in 0..24 && onlineMargin in 8..40 &&
            OnlineNovelReaderPreferences.Theme.entries.any { it.name == onlineTheme } &&
            epubFontSize in 50..200 && epubLine in 100..240 && epubSpacing in -32..48 && epubMargin in 0..64 &&
            epubTheme in setOf("system", "white", "gray", "black", "custom") &&
            listOf(onlineWallpaper, epubWallpaper, shelfWallpaper, onlineShelfWallpaper).all { it in 0..15 } &&
            cardOpacity in 85..100

    fun apply(context: Context, settings: AppSettings) {
        require(validated())
        val color = ColorScheme.getAvailableList().firstOrNull { it.name == scheme }
            ?: throw IllegalArgumentException("Unavailable color scheme")
        val prefs = onlinePrefs(context)
        OnlineNovelReaderPreferences.load(prefs).copy(
            fontSize = onlineFontSize, linePercent = onlineLine, spacing = onlineSpacing,
            margin = onlineMargin, theme = OnlineNovelReaderPreferences.Theme.valueOf(onlineTheme),
            wallpaperPercent = onlineWallpaper,
        ).save(prefs)
        settings.applyEpubTypography(epubFontSize, epubLine, epubSpacing, epubMargin, settings.epubLetterSpacing)
        settings.epubTheme = epubTheme
        settings.epubWallpaperOpacity = epubWallpaper
        ShelfWallpaperPreferences.save(context, shelfWallpaper)
        OnlineShelfAppearance(onlineShelfWallpaper, cardOpacity).save(context)
        settings.applySavedAppearanceTheme(color, nightMode, amoled)
    }

    companion object {
        private fun onlinePrefs(context: Context) = context.applicationContext.getSharedPreferences(
            "legado_online_reader_settings", Context.MODE_PRIVATE)
        fun capture(name: String, context: Context, settings: AppSettings): SavedAppearance {
            val online = OnlineNovelReaderPreferences.load(onlinePrefs(context))
            val shelf = OnlineShelfAppearance.load(context)
            return SavedAppearance(name.trim(), settings.colorScheme.name, settings.theme, settings.isAmoledTheme,
                online.fontSize, online.linePercent, online.spacing, online.margin, online.theme.name,
                online.wallpaperPercent, settings.epubFontSize.coerceIn(50, 200),
                settings.epubLineHeight.coerceIn(100, 240), settings.epubParagraphSpacing.coerceIn(-32, 48),
                settings.epubHorizontalPadding.coerceIn(0, 64), settings.epubTheme,
                settings.epubWallpaperOpacity, ShelfWallpaperPreferences.opacity(context),
                shelf.wallpaperOpacity, shelf.cardOpacity)
        }
    }
}

internal class SavedAppearanceStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("tsubaki_theme_workshop", Context.MODE_PRIVATE)
    fun load(): List<SavedAppearance> = decode(prefs.getString("snapshots", null).orEmpty())
    fun save(item: SavedAppearance) {
        require(item.validated())
        val current = load()
        require(current.none { it.name == item.name })
        require(current.size < LIMIT)
        write(current + item)
    }
    fun remove(name: String) = write(load().filterNot { it.name == name })
    private fun write(items: List<SavedAppearance>) {
        prefs.edit().putString("snapshots", Json.encodeToString(kotlinx.serialization.builtins.ListSerializer(SavedAppearance.serializer()), items)).apply()
    }
    companion object {
        const val LIMIT = 20
        fun decode(value: String): List<SavedAppearance> {
            if (value.isBlank()) return emptyList()
            require(value.length <= 65536)
            val items = Json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(SavedAppearance.serializer()), value)
            require(items.size <= LIMIT && items.all { it.validated() } && items.map { it.name }.distinct().size == items.size)
            return items
        }
    }
}
