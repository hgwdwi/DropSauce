package org.koitharu.kotatsu.settings.appearance

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import org.koitharu.kotatsu.legado.BookReadingProfiles
import org.koitharu.kotatsu.legado.OnlineReaderWallpaperStore
import org.koitharu.kotatsu.legado.OnlineReaderWallpaperStore.Scope
import org.koitharu.kotatsu.reader.ui.epub.LocalBookTypographyStore
import javax.inject.Inject

@AndroidEntryPoint
class BookPersonalizationDialog : ComposeAlertDialogFragment() {
    @Inject lateinit var settings: AppSettings
    private enum class Category(val title: Int, val limit: Int) {
        ONLINE_PROFILE(R.string.rc26_manage_online_profile, 128),
        LOCAL_PROFILE(R.string.rc26_manage_local_profile, 128),
        COMIC_ZOOM(R.string.rc26_manage_comic_zoom, 128),
        ONLINE_WALLPAPER(R.string.rc26_manage_online_wallpaper, 32),
        LOCAL_WALLPAPER(R.string.rc26_manage_local_wallpaper, 32),
    }
    private data class Usage(val count: Int, val bytes: Long? = null)
    private var usage by mutableStateOf<Map<Category, Usage>>(emptyMap())
    private var busy by mutableStateOf(false)
    private var failed by mutableStateOf(false)
    private var confirm by mutableStateOf<Category?>(null)

    private fun refresh(clear: Category? = null) {
        if (busy || view == null) return
        val app = requireContext().applicationContext
        busy = true
        failed = false
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val online = BookReadingProfiles(app.getSharedPreferences("online_book_reading_profiles", Context.MODE_PRIVATE))
                    val local = LocalBookTypographyStore(app.getSharedPreferences("local_book_typography", Context.MODE_PRIVATE))
                    val cleared = when (clear) {
                        null -> true
                        Category.ONLINE_PROFILE -> online.clearAll()
                        Category.LOCAL_PROFILE -> local.clearAll()
                        Category.COMIC_ZOOM -> settings.clearComicBookZoom()
                        Category.ONLINE_WALLPAPER -> OnlineReaderWallpaperStore.clearBookWallpapers(app, Scope.ONLINE)
                        Category.LOCAL_WALLPAPER -> OnlineReaderWallpaperStore.clearBookWallpapers(app, Scope.EPUB)
                    }
                    val onlineImages = OnlineReaderWallpaperStore.bookUsage(app, Scope.ONLINE)
                    val localImages = OnlineReaderWallpaperStore.bookUsage(app, Scope.EPUB)
                    mapOf(
                        Category.ONLINE_PROFILE to Usage(online.count()),
                        Category.LOCAL_PROFILE to Usage(local.count()),
                        Category.COMIC_ZOOM to Usage(settings.countComicBookZoom()),
                        Category.ONLINE_WALLPAPER to Usage(onlineImages.count, onlineImages.bytes),
                        Category.LOCAL_WALLPAPER to Usage(localImages.count, localImages.bytes),
                    ) to cleared
                }
                usage = result.first
                failed = !result.second
                if (clear == Category.LOCAL_WALLPAPER && result.second) settings.epubWallpaperRevision++
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { failed = true }
            finally { busy = false }
        }
    }

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) { refresh() }
        ExpressiveDialogCard(
            icon = null,
            title = stringResource(R.string.rc26_personalization_center),
            cornerAction = DialogCornerAction(icon = painterResource(R.drawable.ic_close),
                label = stringResource(android.R.string.cancel), onClick = { if (!busy) dismiss() }),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.rc26_manage_hint), style = MaterialTheme.typography.bodySmall)
                Category.entries.forEach { category ->
                    val value = usage[category]
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(category.title))
                            if (value != null) {
                                Text(stringResource(R.string.rc26_manage_capacity, value.count, category.limit),
                                    style = MaterialTheme.typography.bodySmall)
                                value.bytes?.let {
                                    Text(android.text.format.Formatter.formatFileSize(requireContext(), it),
                                        style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                        TextButton(enabled = !busy && (value?.count ?: 0) > 0,
                            onClick = { confirm = category }) {
                            Text(stringResource(R.string.rc26_manage_clear))
                        }
                    }
                }
                if (busy) Text(stringResource(R.string.tsubaki_legado_loading))
                if (failed) Text(stringResource(R.string.rc26_manage_failed), color = MaterialTheme.colorScheme.error)
                OutlinedButton(enabled = !busy, onClick = { refresh() }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.rc26_manage_refresh))
                }
            }
        }
        confirm?.let { category ->
            AlertDialog(onDismissRequest = { confirm = null },
                title = { Text(stringResource(R.string.rc26_manage_clear)) },
                text = { Text(stringResource(R.string.rc26_manage_confirm, stringResource(category.title))) },
                confirmButton = { TextButton(onClick = { confirm = null; refresh(category) }) {
                    Text(stringResource(R.string.rc26_manage_clear))
                } },
                dismissButton = { TextButton(onClick = { confirm = null }) { Text(stringResource(android.R.string.cancel)) } })
        }
    }

    companion object { const val TAG = "book-personalization-center" }
}
