package org.koitharu.kotatsu.local.ui

import android.content.Context
import android.graphics.Bitmap
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koitharu.kotatsu.R
import org.koitharu.kotatsu.core.ui.ComposeAlertDialogFragment
import org.koitharu.kotatsu.core.ui.dialog.DialogCornerAction
import org.koitharu.kotatsu.core.ui.dialog.ExpressiveDialogCard
import org.koitharu.kotatsu.legado.OnlineReaderWallpaper
import org.koitharu.kotatsu.legado.OnlineReaderWallpaperStore
import kotlin.math.roundToInt

internal object ShelfWallpaperPreferences {
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(
        "tsubaki_shelf_appearance", Context.MODE_PRIVATE)
    fun opacity(context: Context): Int = runCatching { prefs(context).getInt("opacity", 8) }
        .getOrDefault(8).coerceIn(0, 15)
    fun save(context: Context, value: Int) {
        prefs(context).edit().putInt("opacity", value.coerceIn(0, 15)).apply()
    }
}

/** Local-library-only settings; source, book and reading records are never edited. */
class ShelfWallpaperSettingsDialog : ComposeAlertDialogFragment() {
    private var image by mutableStateOf<Bitmap?>(null)
    private var opacity by mutableIntStateOf(8)
    private var busy by mutableStateOf(false)
    private var failed by mutableStateOf(false)
    private val picker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) change(true) { it.importImage(uri) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        opacity = ShelfWallpaperPreferences.opacity(requireContext())
    }

    private fun notifyLibrary() {
        parentFragmentManager.setFragmentResult(RESULT, Bundle())
    }

    private fun change(modified: Boolean, action: (OnlineReaderWallpaperStore) -> Bitmap?) {
        if (busy || view == null) return
        val store = OnlineReaderWallpaperStore(requireContext(), OnlineReaderWallpaperStore.Scope.SHELF)
        busy = true
        failed = false
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                image = withContext(Dispatchers.IO) { action(store) }
                if (modified) notifyLibrary()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
            } finally {
                busy = false
            }
        }
    }

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) { change(false) { it.load() } }
        ExpressiveDialogCard(
            icon = null,
            title = stringResource(R.string.rc21_shelf_appearance),
            cornerAction = DialogCornerAction(
                icon = painterResource(R.drawable.ic_close),
                label = stringResource(android.R.string.cancel),
                onClick = ::dismiss,
            ),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.rc21_shelf_wallpaper_hint), style = MaterialTheme.typography.bodySmall)
                Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surface) {
                    Box(Modifier.fillMaxWidth().height(128.dp), contentAlignment = Alignment.Center) {
                        OnlineReaderWallpaper(image, opacity, Modifier.matchParentSize(), OnlineReaderWallpaperStore.Scope.SHELF)
                        Text(stringResource(R.string.rc21_shelf_preview), style = MaterialTheme.typography.titleMedium)
                    }
                }
                Row {
                    TextButton(enabled = !busy, onClick = { picker.launch("image/*") }) {
                        Text(stringResource(R.string.rc21_wallpaper_choose))
                    }
                    TextButton(enabled = !busy && (image != null || failed), onClick = {
                        change(true) { it.clear(); null }
                    }) { Text(stringResource(R.string.rc21_wallpaper_clear)) }
                }
                if (busy) Text(stringResource(R.string.tsubaki_legado_loading))
                if (failed) Text(stringResource(R.string.rc21_wallpaper_error), color = MaterialTheme.colorScheme.error)
                if (image != null) {
                    Text(stringResource(R.string.rc21_wallpaper_opacity, opacity))
                    Slider(value = opacity.toFloat(), valueRange = 0f..15f, onValueChange = {
                        opacity = it.roundToInt().coerceIn(0, 15)
                        ShelfWallpaperPreferences.save(requireContext(), opacity)
                    }, onValueChangeFinished = ::notifyLibrary)
                }
                TextButton(onClick = { notifyLibrary(); dismiss() }) { Text(stringResource(android.R.string.ok)) }
            }
        }
    }

    companion object {
        const val RESULT = "rc21_local_shelf_appearance_changed"
        const val TAG = "rc21_local_shelf_appearance"
    }
}
