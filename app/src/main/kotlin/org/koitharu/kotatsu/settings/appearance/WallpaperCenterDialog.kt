package org.koitharu.kotatsu.settings.appearance

import android.content.Context
import android.graphics.Bitmap
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koitharu.kotatsu.R
import org.koitharu.kotatsu.core.prefs.AppSettings
import org.koitharu.kotatsu.core.ui.ComposeAlertDialogFragment
import org.koitharu.kotatsu.core.ui.dialog.DialogCornerAction
import org.koitharu.kotatsu.core.ui.dialog.ExpressiveDialogCard
import org.koitharu.kotatsu.legado.OnlineReaderWallpaper
import org.koitharu.kotatsu.legado.OnlineReaderWallpaperStore
import org.koitharu.kotatsu.legado.OnlineReaderWallpaperStore.Scope
import org.koitharu.kotatsu.legado.OnlineShelfAppearance
import org.koitharu.kotatsu.legado.WallpaperPlacement
import org.koitharu.kotatsu.legado.WallpaperEffect
import org.koitharu.kotatsu.legado.WallpaperPlacementStore
import org.koitharu.kotatsu.local.ui.ShelfWallpaperPreferences
import javax.inject.Inject
import kotlin.math.roundToInt

/** Edits the existing four wallpaper slots, never creates a second settings store. */
@AndroidEntryPoint
class WallpaperCenterDialog : ComposeAlertDialogFragment() {
    @Inject lateinit var settings: AppSettings

    private var selected by mutableStateOf(Scope.ONLINE)
    private var pendingPick by mutableStateOf<Scope?>(null)
    private var image by mutableStateOf<Bitmap?>(null)
    private var opacity by mutableIntStateOf(8)
    private var cardOpacity by mutableIntStateOf(90)
    private var placement by mutableStateOf(WallpaperPlacement())
    private var busy by mutableStateOf(false)
    private var failed by mutableStateOf(false)

    private val picker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val target = pendingPick
        pendingPick = null
        if (target != null && view != null) {
            selected = target
            readOpacity()
            if (uri != null) change(target, true) { it.importImage(uri) }
            else change(target, false) { it.load() }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        selected = Scope.entries.firstOrNull { it.name == savedInstanceState?.getString("slot") } ?: Scope.ONLINE
        pendingPick = Scope.entries.firstOrNull { it.name == savedInstanceState?.getString("pending") }
        readOpacity()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("slot", selected.name)
        outState.putString("pending", pendingPick?.name)
        super.onSaveInstanceState(outState)
    }

    private fun onlinePrefs() = requireContext().applicationContext.getSharedPreferences(
        "legado_online_reader_settings", Context.MODE_PRIVATE)

    private fun readOpacity() {
        val context = requireContext()
        val shelf = OnlineShelfAppearance.load(context)
        cardOpacity = shelf.cardOpacity
        placement = WallpaperPlacementStore.load(context, selected)
        opacity = when (selected) {
            Scope.ONLINE -> runCatching { onlinePrefs().getInt("wallpaper_percent", 8) }.getOrDefault(8)
            Scope.EPUB -> settings.epubWallpaperOpacity
            Scope.SHELF -> ShelfWallpaperPreferences.opacity(context)
            Scope.ONLINE_SHELF -> shelf.wallpaperOpacity
        }.coerceIn(0, 15)
    }

    private fun saveOpacity(value: Int) {
        opacity = value.coerceIn(0, 15)
        val context = requireContext()
        when (selected) {
            Scope.ONLINE -> onlinePrefs().edit().putInt("wallpaper_percent", opacity).apply()
            Scope.EPUB -> settings.epubWallpaperOpacity = opacity
            Scope.SHELF -> ShelfWallpaperPreferences.save(context, opacity)
            Scope.ONLINE_SHELF -> OnlineShelfAppearance.load(context).copy(wallpaperOpacity = opacity).save(context)
        }
    }

    private fun savePlacement(value: WallpaperPlacement) {
        placement = value.normalized()
        WallpaperPlacementStore.save(requireContext(), selected, placement)
    }

    private fun placementFinished() {
        if (selected == Scope.EPUB) settings.epubWallpaperRevision++
    }

    private fun change(scope: Scope, modified: Boolean, action: (OnlineReaderWallpaperStore) -> Bitmap?) {
        if (busy || view == null || selected != scope) return
        val store = OnlineReaderWallpaperStore(requireContext(), scope)
        busy = true
        failed = false
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { action(store) }
                if (modified && scope == Scope.EPUB) settings.epubWallpaperRevision++
                if (selected == scope) image = result
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
            } finally {
                busy = false
            }
        }
    }

    private fun select(scope: Scope) {
        if (busy || pendingPick != null || selected == scope) return
        selected = scope
        image = null
        readOpacity()
        change(scope, false) { it.load() }
    }

    private fun label(scope: Scope): Int = when (scope) {
        Scope.ONLINE -> R.string.rc21_slot_online
        Scope.EPUB -> R.string.rc21_slot_epub
        Scope.SHELF -> R.string.rc21_slot_local_shelf
        Scope.ONLINE_SHELF -> R.string.rc21_slot_online_shelf
    }

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) { if (pendingPick == null) change(selected, false) { it.load() } }
        val unlocked = !busy && pendingPick == null
        val shelf = selected == Scope.SHELF || selected == Scope.ONLINE_SHELF
        ExpressiveDialogCard(
            icon = null,
            title = stringResource(R.string.rc21_wallpaper_center),
            cornerAction = DialogCornerAction(
                icon = painterResource(R.drawable.ic_close),
                label = stringResource(android.R.string.cancel),
                onClick = { if (unlocked) dismiss() },
            ),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.rc21_wallpaper_center_hint), style = MaterialTheme.typography.bodySmall)
                Scope.entries.forEach { scope ->
                    OutlinedButton(
                        enabled = unlocked && selected != scope,
                        onClick = { select(scope) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(label(scope)))
                    }
                }
                Text(stringResource(label(selected)), style = MaterialTheme.typography.titleMedium)
                Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surface) {
                    Box(Modifier.fillMaxWidth().height(112.dp), contentAlignment = Alignment.Center) {
                        OnlineReaderWallpaper(image, opacity, Modifier.matchParentSize(), selected)
                        if (selected == Scope.ONLINE_SHELF) {
                            Surface(shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceContainerLow.copy(
                                    alpha = OnlineShelfAppearance(opacity, cardOpacity).effectiveCardAlpha(image != null)),
                                contentColor = MaterialTheme.colorScheme.onSurface) {
                                Text(stringResource(R.string.rc21_online_shelf_preview))
                            }
                        } else Text(stringResource(R.string.rc21_theme_preview))
                    }
                }
                if (!busy && !failed && pendingPick == null) {
                    Text(stringResource(if (image == null) R.string.rc21_wallpaper_none else R.string.rc21_wallpaper_set))
                }
                TextButton(enabled = unlocked, onClick = {
                    pendingPick = selected
                    try {
                        picker.launch("image/*")
                    } catch (_: Exception) {
                        pendingPick = null
                        failed = true
                    }
                }) { Text(stringResource(R.string.rc21_wallpaper_choose)) }
                TextButton(enabled = unlocked && (image != null || failed), onClick = {
                    change(selected, true) { it.clear(); null }
                }) { Text(stringResource(R.string.rc21_wallpaper_clear)) }
                if (busy) Text(stringResource(R.string.tsubaki_legado_loading))
                if (failed) Text(stringResource(R.string.rc21_wallpaper_error), color = MaterialTheme.colorScheme.error)
                Text(stringResource(R.string.rc21_wallpaper_opacity, opacity))
                Slider(value = opacity.toFloat(), valueRange = 0f..15f, enabled = unlocked,
                    onValueChange = { saveOpacity(it.roundToInt()) })
                if (image != null) {
                    Text(stringResource(R.string.rc22_wallpaper_crop_hint), style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.rc22_wallpaper_zoom, placement.zoom))
                    Slider(value = placement.zoom.toFloat(), valueRange = 100f..200f, enabled = unlocked,
                        onValueChange = { savePlacement(placement.copy(zoom = it.roundToInt())) },
                        onValueChangeFinished = ::placementFinished)
                    Text(stringResource(R.string.rc22_wallpaper_x, placement.x))
                    Slider(value = placement.x.toFloat(), valueRange = 0f..100f, enabled = unlocked,
                        onValueChange = { savePlacement(placement.copy(x = it.roundToInt())) },
                        onValueChangeFinished = ::placementFinished)
                    Text(stringResource(R.string.rc22_wallpaper_y, placement.y))
                    Slider(value = placement.y.toFloat(), valueRange = 0f..100f, enabled = unlocked,
                        onValueChange = { savePlacement(placement.copy(y = it.roundToInt())) },
                        onValueChangeFinished = ::placementFinished)
                    TextButton(enabled = unlocked, onClick = { savePlacement(placement.copy(zoom = 100, x = 50, y = 50)); placementFinished() }) {
                        Text(stringResource(R.string.rc22_wallpaper_crop_reset))
                    }
                    Text(stringResource(R.string.rc22_effect_title), style = MaterialTheme.typography.titleMedium)
                    WallpaperEffect.entries.forEach { effect ->
                        OutlinedButton(enabled = unlocked && placement.effect != effect,
                            onClick = { savePlacement(placement.copy(effect = effect)); placementFinished() },
                            modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(when (effect) {
                                WallpaperEffect.ORIGINAL -> R.string.rc22_effect_original
                                WallpaperEffect.MUTED -> R.string.rc22_effect_muted
                                WallpaperEffect.MONOCHROME -> R.string.rc22_effect_mono
                            }))
                        }
                    }
                    Text(stringResource(R.string.rc22_effect_veil, placement.veil))
                    Slider(value = placement.veil.toFloat(), valueRange = 0f..80f, enabled = unlocked,
                        onValueChange = { savePlacement(placement.copy(veil = it.roundToInt())) },
                        onValueChangeFinished = ::placementFinished)
                    if (shelf) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.rc22_effect_enhanced), Modifier.weight(1f))
                            Switch(checked = placement.enhanced, enabled = unlocked,
                                onCheckedChange = { savePlacement(placement.copy(enhanced = it)); placementFinished() })
                        }
                    }
                    Text(stringResource(R.string.rc22_effect_actual,
                        (placement.effectiveOpacity(opacity, shelf) * 100f).roundToInt()),
                        style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.rc22_effect_hint), style = MaterialTheme.typography.bodySmall)
                    TextButton(enabled = unlocked, onClick = {
                        savePlacement(placement.copy(effect = WallpaperEffect.ORIGINAL, veil = 0, enhanced = false))
                        placementFinished()
                    }) { Text(stringResource(R.string.rc22_effect_reset)) }
                }
                if (selected == Scope.ONLINE_SHELF) {
                    Text(stringResource(R.string.rc21_card_opacity, cardOpacity))
                    Slider(value = cardOpacity.toFloat(), valueRange = 85f..100f, enabled = unlocked,
                        onValueChange = {
                            cardOpacity = it.roundToInt().coerceIn(85, 100)
                            OnlineShelfAppearance.load(requireContext()).copy(cardOpacity = cardOpacity).save(requireContext())
                        })
                }
                TextButton(enabled = unlocked, onClick = { placementFinished(); dismiss() }) { Text(stringResource(android.R.string.ok)) }
            }
        }
    }

    companion object { const val TAG = "rc21_wallpaper_center" }
}
