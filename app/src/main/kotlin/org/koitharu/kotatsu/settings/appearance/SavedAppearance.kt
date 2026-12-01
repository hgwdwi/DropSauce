package org.koitharu.kotatsu.settings.appearance

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.koitharu.kotatsu.core.prefs.AppSettings
import org.koitharu.kotatsu.core.prefs.ColorScheme
import org.koitharu.kotatsu.legado.OnlineNovelReaderPreferences
import org.koitharu.kotatsu.legado.PaperTexture
import org.koitharu.kotatsu.legado.ReadingParagraphs
import org.koitharu.kotatsu.legado.OnlineShelfAppearance
import org.koitharu.kotatsu.legado.OnlineReaderWallpaperStore.Scope
import org.koitharu.kotatsu.legado.WallpaperEffect
import org.koitharu.kotatsu.legado.WallpaperPlacement
import org.koitharu.kotatsu.legado.WallpaperPlacementStore
import org.koitharu.kotatsu.local.ui.ShelfWallpaperPreferences

/** Optional for backward compatibility: old snapshots leave new placement settings unchanged. */
@Serializable
internal data class SavedWallpaperPlacement(
    val zoom: Int,
    val x: Int,
    val y: Int,
    val effect: String,
    val veil: Int,
    val enhanced: Boolean,
) {
    fun validated(scope: Scope) = zoom in 100..200 && x in 0..100 && y in 0..100 &&
        veil in 0..80 && WallpaperEffect.entries.any { it.name == effect } &&
        (!enhanced || scope == Scope.SHELF || scope == Scope.ONLINE_SHELF)

    fun placement() = WallpaperPlacement(zoom, x, y, WallpaperEffect.valueOf(effect), veil, enhanced)

    companion object {
        fun capture(context: Context, scope: Scope): SavedWallpaperPlacement {
            val p = WallpaperPlacementStore.load(context, scope)
            return SavedWallpaperPlacement(p.zoom, p.x, p.y, p.effect.name, p.veil,
                p.enhanced && (scope == Scope.SHELF || scope == Scope.ONLINE_SHELF))
        }
    }
}

/** Optional RC23 visual settings; absent in legacy snapshots and never controls playback. */
@Serializable
internal data class SavedReadingLayout(
    val onlinePaperTexture: Int,
    val onlineParagraphIndent: Int,
    val onlineColumnWidth: Int,
    val epubPaperTexture: Int,
    val epubParagraphIndent: Int,
) {
    fun validated(): Boolean =
        onlinePaperTexture in 0..PaperTexture.MAX_MODE &&
            epubPaperTexture in 0..PaperTexture.MAX_MODE &&
            onlineParagraphIndent in 0..2 && epubParagraphIndent in 0..2 &&
            onlineColumnWidth in ReadingParagraphs.columnWidths
}

/** A local snapshot of supported appearance settings, not image or font file contents. */
@Serializable
internal data class SavedAppearance(
    val name: String,
    val scheme: String,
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
    val placements: Map<String, SavedWallpaperPlacement>? = null,
    val readingLayout: SavedReadingLayout? = null,
) {
    fun validated(): Boolean =
        name.isNotBlank() && name.length <= 40 && name == name.trim() &&
            name.none { it.isISOControl() } &&
            ColorScheme.entries.any { it.name == scheme } &&
            onlineFontSize in 12..36 && onlineLine in 120..220 && onlineSpacing in 0..24 && onlineMargin in 8..40 &&
            OnlineNovelReaderPreferences.Theme.entries.any { it.name == onlineTheme } &&
            epubFontSize in 50..200 && epubLine in 100..240 && epubSpacing in -32..48 && epubMargin in 0..64 &&
            epubTheme in setOf("system", "white", "gray", "black", "custom") &&
            listOf(onlineWallpaper, epubWallpaper, shelfWallpaper, onlineShelfWallpaper).all { it in 0..15 } &&
            cardOpacity in 85..100 && (readingLayout == null || readingLayout.validated()) && (placements == null ||
                (placements.keys == Scope.entries.map { it.name }.toSet() &&
                    Scope.entries.all { placements[it.name]?.validated(it) == true }))

    fun apply(context: Context, settings: AppSettings) {
        require(validated())
        val color = ColorScheme.getAvailableList().firstOrNull { it.name == scheme }
            ?: throw IllegalArgumentException("Unavailable color scheme")
        val prefs = onlinePrefs(context)
        val online = OnlineNovelReaderPreferences.load(prefs)
        online.copy(
            fontSize = onlineFontSize, linePercent = onlineLine, spacing = onlineSpacing,
            margin = onlineMargin, theme = OnlineNovelReaderPreferences.Theme.valueOf(onlineTheme),
            wallpaperPercent = onlineWallpaper,
            automaticTheme = false,
            paperTexture = readingLayout?.onlinePaperTexture ?: online.paperTexture,
            paragraphIndent = readingLayout?.onlineParagraphIndent ?: online.paragraphIndent,
            columnWidth = readingLayout?.onlineColumnWidth ?: online.columnWidth,
        ).save(prefs)
        readingLayout?.let {
            settings.epubPaperTexture = it.epubPaperTexture
            settings.epubParagraphIndent = it.epubParagraphIndent
        }
        settings.applyEpubTypography(epubFontSize, epubLine, epubSpacing, epubMargin, settings.epubLetterSpacing)
        settings.epubTheme = epubTheme
        settings.epubWallpaperOpacity = epubWallpaper
        ShelfWallpaperPreferences.save(context, shelfWallpaper)
        OnlineShelfAppearance(onlineShelfWallpaper, cardOpacity).save(context)
        placements?.let { values ->
            Scope.entries.forEach { scope ->
                WallpaperPlacementStore.save(context, scope, values.getValue(scope.name).placement())
            }
            settings.epubWallpaperRevision++
        }
        settings.setColorScheme(color)
    }

    companion object {
        private fun onlinePrefs(context: Context) = context.applicationContext.getSharedPreferences(
            "legado_online_reader_settings", Context.MODE_PRIVATE)
        fun capture(name: String, context: Context, settings: AppSettings): SavedAppearance {
            val online = OnlineNovelReaderPreferences.load(onlinePrefs(context))
            val shelf = OnlineShelfAppearance.load(context)
            return SavedAppearance(name.trim(), settings.colorScheme.name,
                online.fontSize, online.linePercent, online.spacing, online.margin, online.theme.name,
                online.wallpaperPercent, settings.epubFontSize.coerceIn(50, 200),
                settings.epubLineHeight.coerceIn(100, 240), settings.epubParagraphSpacing.coerceIn(-32, 48),
                settings.epubHorizontalPadding.coerceIn(0, 64), settings.epubTheme,
                settings.epubWallpaperOpacity, ShelfWallpaperPreferences.opacity(context),
                shelf.wallpaperOpacity, shelf.cardOpacity,
                Scope.entries.associate { it.name to SavedWallpaperPlacement.capture(context, it) },
                SavedReadingLayout(online.paperTexture, online.paragraphIndent, online.columnWidth,
                    settings.epubPaperTexture, settings.epubParagraphIndent))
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
