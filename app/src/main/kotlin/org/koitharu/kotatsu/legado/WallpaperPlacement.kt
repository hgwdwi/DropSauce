package org.koitharu.kotatsu.legado

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import org.koitharu.kotatsu.legado.OnlineReaderWallpaperStore.Scope
import kotlin.math.max

/** Cover crop: normalized physical left/top to right/bottom anchors; no uncovered pixels. */
internal enum class WallpaperEffect(val saturation: Float) { ORIGINAL(1f), MUTED(0.45f), MONOCHROME(0f) }

internal data class WallpaperPlacement(
    val zoom: Int = 100, val x: Int = 50, val y: Int = 50,
    val effect: WallpaperEffect = WallpaperEffect.ORIGINAL,
    val veil: Int = 0,
    val enhanced: Boolean = false,
) {
    fun normalized() = copy(zoom = zoom.coerceIn(100, 200), x = x.coerceIn(0, 100), y = y.coerceIn(0, 100),
        veil = veil.coerceIn(0, 80))

    /** The veil mixes the image into the underlying surface; reading scopes retain the 15% ceiling. */
    fun effectiveOpacity(percent: Int, allowEnhanced: Boolean): Float {
        val strength = if (allowEnhanced && enhanced) 2f else 1f
        return percent.coerceIn(0, 15) / 100f * strength * (1f - veil.coerceIn(0, 80) / 100f)
    }
    fun destination(sourceWidth: Int, sourceHeight: Int, width: Float, height: Float): WallpaperRect {
        require(sourceWidth > 0 && sourceHeight > 0 && width > 0 && height > 0)
        val p = normalized()
        val scale = max(width / sourceWidth, height / sourceHeight) * p.zoom / 100f
        val w = max(width, sourceWidth * scale)
        val h = max(height, sourceHeight * scale)
        // Subtract from positive zero to canonicalize zero offsets (including zero overflow).
        return WallpaperRect(0f - (w - width) * p.x / 100f, 0f - (h - height) * p.y / 100f, w, h)
    }
}

internal data class WallpaperRect(val left: Float, val top: Float, val width: Float, val height: Float)

internal object WallpaperPlacementStore {
    fun prefs(context: Context): SharedPreferences = context.applicationContext.getSharedPreferences(
        "tsubaki_wallpaper_placement", Context.MODE_PRIVATE)
    private fun key(scope: Scope, suffix: String) = scope.name + "_" + suffix
    fun load(context: Context, scope: Scope): WallpaperPlacement {
        val p = prefs(context)
        fun number(suffix: String, default: Int) = runCatching { p.getInt(key(scope, suffix), default) }.getOrDefault(default)
        val effect = runCatching { p.getString(key(scope, "effect"), null) }.getOrNull()
        return WallpaperPlacement(number("zoom", 100), number("x", 50), number("y", 50),
            WallpaperEffect.entries.firstOrNull { it.name == effect } ?: WallpaperEffect.ORIGINAL,
            number("veil", 0), runCatching { p.getBoolean(key(scope, "enhanced"), false) }.getOrDefault(false)).normalized()
    }
    fun save(context: Context, scope: Scope, placement: WallpaperPlacement) {
        val p = placement.normalized()
        prefs(context).edit().putInt(key(scope, "zoom"), p.zoom)
            .putInt(key(scope, "x"), p.x).putInt(key(scope, "y"), p.y)
            .putString(key(scope, "effect"), p.effect.name).putInt(key(scope, "veil"), p.veil)
            .putBoolean(key(scope, "enhanced"), p.enhanced).apply()
    }
}

@Composable
internal fun rememberWallpaperPlacement(scope: Scope): WallpaperPlacement {
    val context = LocalContext.current.applicationContext
    var placement by remember(context, scope) { mutableStateOf(WallpaperPlacementStore.load(context, scope)) }
    DisposableEffect(context, scope) {
        val prefs = WallpaperPlacementStore.prefs(context)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            placement = WallpaperPlacementStore.load(context, scope)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        placement = WallpaperPlacementStore.load(context, scope)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return placement
}
