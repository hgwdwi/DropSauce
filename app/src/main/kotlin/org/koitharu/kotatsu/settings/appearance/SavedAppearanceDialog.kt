package org.koitharu.kotatsu.settings.appearance

import android.os.Bundle
import android.net.Uri
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dagger.hilt.android.AndroidEntryPoint
import org.koitharu.kotatsu.R
import org.koitharu.kotatsu.core.prefs.AppSettings
import org.koitharu.kotatsu.core.prefs.ColorScheme
import org.koitharu.kotatsu.legado.OnlineNovelReaderPreferences
import org.koitharu.kotatsu.legado.readerColorScheme
import org.koitharu.kotatsu.legado.PaperTextureLayer
import org.koitharu.kotatsu.legado.visuallyIndented
import androidx.compose.foundation.layout.Box
import org.koitharu.kotatsu.core.ui.ComposeAlertDialogFragment
import org.koitharu.kotatsu.core.ui.dialog.DialogCornerAction
import org.koitharu.kotatsu.core.ui.dialog.ExpressiveDialogCard
import javax.inject.Inject

@AndroidEntryPoint
class SavedAppearanceDialog : ComposeAlertDialogFragment() {
    @Inject lateinit var settings: AppSettings
    private val store by lazy { SavedAppearanceStore(requireContext()) }
    private var items by mutableStateOf(emptyList<SavedAppearance>())
    private var name by mutableStateOf("")
    private var failed by mutableStateOf(false)
    private var readable by mutableStateOf(true)
    private var pendingApply by mutableStateOf<SavedAppearance?>(null)
    private var pendingRemove by mutableStateOf<SavedAppearance?>(null)
    private var pendingImport by mutableStateOf<SavedAppearance?>(null)
    private var importName by mutableStateOf("")
    private var pendingExport by mutableStateOf<SavedAppearance?>(null)
    private var pickerActive by mutableStateOf(false)
    private var busy by mutableStateOf(false)
    private var exported by mutableStateOf(false)

    private val importPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        pickerActive = false
        if (uri != null) exchange { readTheme(uri) }
    }
    private val exportPicker = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        pickerActive = false
        val theme = pendingExport
        pendingExport = null
        if (uri != null && theme != null) exchange { writeTheme(uri, theme) }
    }

    private fun exchange(action: suspend () -> Unit) {
        if (busy || view == null) return
        busy = true
        failed = false
        exported = false
        viewLifecycleOwner.lifecycleScope.launch {
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { failed = true }
            finally { busy = false }
        }
    }

    private suspend fun readTheme(uri: Uri) {
        require(uri.scheme == "content")
        val resolver = requireContext().applicationContext.contentResolver
        val theme = withContext(Dispatchers.IO) {
            resolver.openInputStream(uri)?.use(ThemeExchange::read) ?: error("Cannot open theme")
        }
        importName = theme.name
        pendingImport = theme
    }

    private suspend fun writeTheme(uri: Uri, theme: SavedAppearance) {
        require(uri.scheme == "content")
        val resolver = requireContext().applicationContext.contentResolver
        withContext(Dispatchers.IO) {
            val bytes = ThemeExchange.encode(theme)
            resolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } ?: error("Cannot write theme")
        }
        exported = true
    }

    private fun launchImport() {
        pickerActive = true
        try { importPicker.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }
        catch (_: Exception) { pickerActive = false; failed = true }
    }

    private fun launchExport(theme: SavedAppearance) {
        pendingExport = theme
        pickerActive = true
        try { exportPicker.launch("tsubaki-theme.json") }
        catch (_: Exception) { pickerActive = false; pendingExport = null; failed = true }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        reload()
        pickerActive = savedInstanceState?.getBoolean("picker_active") ?: false
        pendingExport = savedInstanceState?.getString("export_theme")?.let { value ->
            runCatching { ThemeExchange.decode(value.toByteArray(Charsets.UTF_8)) }.getOrNull()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("picker_active", pickerActive)
        pendingExport?.let { outState.putString("export_theme", ThemeExchange.encode(it).decodeToString()) }
        super.onSaveInstanceState(outState)
    }

    private fun reload() {
        try {
            items = store.load()
            readable = true
        } catch (_: Exception) {
            readable = false
            failed = true
        }
    }

    private fun perform(action: () -> Unit) {
        failed = false
        try {
            action()
            reload()
        } catch (_: Exception) {
            failed = true
        }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    override fun Content() {
        val unlocked = readable && !busy && !pickerActive
        ExpressiveDialogCard(
            icon = null,
            title = stringResource(R.string.rc22_workshop),
            cornerAction = DialogCornerAction(
                icon = painterResource(R.drawable.ic_close),
                label = stringResource(android.R.string.cancel),
                onClick = { if (!busy && !pickerActive) dismiss() },
            ),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.rc22_snapshot_hint), style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(value = name, onValueChange = { name = it.take(40) },
                    label = { Text(stringResource(R.string.rc22_snapshot_name)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = unlocked)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = unlocked && name.isNotBlank() && name.none { it.isISOControl() } &&
                        items.size < SavedAppearanceStore.LIMIT && items.none { it.name == name.trim() },
                        onClick = { perform { store.save(SavedAppearance.capture(name, requireContext(), settings)); name = "" } }) {
                        Text(stringResource(R.string.rc22_snapshot_save))
                    }
                    OutlinedButton(enabled = unlocked && items.size < SavedAppearanceStore.LIMIT, onClick = ::launchImport) {
                        Text(stringResource(R.string.rc22_import_theme))
                    }
                }
                if (busy) Text(stringResource(R.string.tsubaki_legado_loading))
                if (exported) Text(stringResource(R.string.rc22_export_done))
                Text(stringResource(R.string.rc22_snapshot_count, items.size, SavedAppearanceStore.LIMIT),
                    style = MaterialTheme.typography.titleSmall)
                LinearProgressIndicator(
                    progress = { items.size.toFloat() / SavedAppearanceStore.LIMIT },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (failed) Text(stringResource(R.string.rc22_snapshot_error), color = MaterialTheme.colorScheme.error)
                items.forEach { item ->
                    SavedThemeCard(item, unlocked,
                        onRestore = { pendingApply = item },
                        onExport = { launchExport(item) },
                        onRemove = { pendingRemove = item })
                }
            }
        }
        pendingImport?.let { theme ->
            AlertDialog(
                onDismissRequest = { pendingImport = null },
                title = { Text(stringResource(R.string.rc22_import_theme)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.rc22_import_hint))
                        SavedThemePreview(theme)
                        Text(stringResource(R.string.rc22_snapshot_summary, theme.onlineFontSize, theme.epubFontSize,
                            theme.onlineWallpaper, theme.cardOpacity))
                        OutlinedTextField(value = importName, onValueChange = { importName = it.take(40) },
                            label = { Text(stringResource(R.string.rc22_snapshot_name)) }, singleLine = true)
                        if (items.any { it.name == importName.trim() }) Text(
                            stringResource(R.string.rc22_import_duplicate), color = MaterialTheme.colorScheme.error)
                    }
                },
                confirmButton = {
                    val candidate = theme.copy(name = importName.trim())
                    TextButton(enabled = unlocked && candidate.validated() &&
                        items.size < SavedAppearanceStore.LIMIT && items.none { it.name == candidate.name },
                        onClick = { pendingImport = null; perform { store.save(candidate) } }) {
                        Text(stringResource(R.string.rc22_import_save))
                    }
                },
                dismissButton = { TextButton(onClick = { pendingImport = null }) { Text(stringResource(android.R.string.cancel)) } },
            )
        }
        pendingApply?.let { item ->
            AlertDialog(onDismissRequest = { pendingApply = null },
                title = { Text(item.name) },
                text = { Text(stringResource(R.string.rc22_snapshot_confirm_restore)) },
                confirmButton = {
                    TextButton(onClick = {
                        pendingApply = null
                        try {
                            item.apply(requireContext(), settings)
                            dismiss()
                        } catch (_: Exception) {
                            failed = true
                        }
                    }) { Text(stringResource(R.string.rc22_snapshot_restore)) }
                },
                dismissButton = { TextButton(onClick = { pendingApply = null }) { Text(stringResource(android.R.string.cancel)) } })
        }
        pendingRemove?.let { item ->
            AlertDialog(onDismissRequest = { pendingRemove = null },
                title = { Text(item.name) },
                text = { Text(stringResource(R.string.rc22_snapshot_confirm_delete)) },
                confirmButton = {
                    TextButton(onClick = { pendingRemove = null; perform { store.remove(item.name) } }) {
                        Text(stringResource(R.string.rc22_snapshot_delete))
                    }
                },
                dismissButton = { TextButton(onClick = { pendingRemove = null }) { Text(stringResource(android.R.string.cancel)) } })
        }
    }

    companion object { const val TAG = "rc22_theme_workshop" }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SavedThemeCard(
    item: SavedAppearance,
    enabled: Boolean,
    onRestore: () -> Unit,
    onExport: () -> Unit,
    onRemove: () -> Unit,
) {
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(item.name, style = MaterialTheme.typography.titleMedium)
            val scheme = ColorScheme.entries.firstOrNull { it.name == item.scheme }
            if (scheme != null) Text(stringResource(scheme.titleResId),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            SavedThemePreview(item)
            Text(stringResource(R.string.rc22_snapshot_summary, item.onlineFontSize, item.epubFontSize,
                item.onlineWallpaper, item.cardOpacity), style = MaterialTheme.typography.bodySmall)
            item.readingLayout?.let { layout ->
                val width = if (layout.onlineColumnWidth == 0) stringResource(R.string.rc23_width_full)
                    else "${layout.onlineColumnWidth} dp"
                Text(stringResource(R.string.rc23_column_width) + ": " + width + " · " +
                    stringResource(R.string.rc23_indent_value, layout.onlineParagraphIndent),
                    style = MaterialTheme.typography.bodySmall)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(enabled = enabled, onClick = onRestore) { Text(stringResource(R.string.rc22_snapshot_restore)) }
                TextButton(enabled = enabled, onClick = onExport) { Text(stringResource(R.string.rc22_export_theme)) }
                TextButton(enabled = enabled, onClick = onRemove) { Text(stringResource(R.string.rc22_snapshot_delete)) }
            }
        }
    }
}

@Composable
private fun SavedThemePreview(item: SavedAppearance) {
    val mode = OnlineNovelReaderPreferences.Theme.valueOf(item.onlineTheme)
    val colors = readerColorScheme(mode, MaterialTheme.colorScheme)
    val layout = item.readingLayout
    Surface(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
        color = colors.background, contentColor = colors.onBackground) {
        Box {
            PaperTextureLayer(layout?.onlinePaperTexture ?: 0, colors.background, Modifier.matchParentSize())
            Text(visuallyIndented(stringResource(R.string.tsubaki_online_preview_text), layout?.onlineParagraphIndent ?: 0),
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                fontSize = item.onlineFontSize.sp,
                lineHeight = (item.onlineFontSize * item.onlineLine / 100f).sp,
                maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
    Text(stringResource(if (mode == OnlineNovelReaderPreferences.Theme.APP)
        R.string.rc24_preview_app else R.string.rc24_preview_fixed),
        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
