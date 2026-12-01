package org.koitharu.kotatsu.legado

import android.content.Context

/** Card alpha applies to the surface only, never text, icons or selection controls. */
internal data class OnlineShelfAppearance(val wallpaperOpacity: Int = 8, val cardOpacity: Int = 90) {
    fun normalized() = copy(wallpaperOpacity = wallpaperOpacity.coerceIn(0, 15), cardOpacity = cardOpacity.coerceIn(85, 100))
    fun effectiveCardAlpha(hasWallpaper: Boolean): Float =
        if (!hasWallpaper || wallpaperOpacity.coerceIn(0, 15) == 0) 1f else cardOpacity.coerceIn(85, 100) / 100f

    fun save(context: Context) {
        val value = normalized()
        prefs(context).edit().putInt("wallpaper_opacity", value.wallpaperOpacity)
            .putInt("card_opacity", value.cardOpacity).apply()
    }

    companion object {
        private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(
            "tsubaki_online_shelf_appearance", Context.MODE_PRIVATE)
        fun load(context: Context): OnlineShelfAppearance {
            val settings = prefs(context)
            return OnlineShelfAppearance(
                runCatching { settings.getInt("wallpaper_opacity", 8) }.getOrDefault(8),
                runCatching { settings.getInt("card_opacity", 90) }.getOrDefault(90),
            ).normalized()
        }
    }
}
