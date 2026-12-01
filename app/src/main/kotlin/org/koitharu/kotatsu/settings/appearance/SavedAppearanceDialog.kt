package org.koitharu.kotatsu.settings.appearance

import android.os.Bundle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        reload()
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

    @Composable
    override fun Content() {
        ExpressiveDialogCard(
            icon = null,
            title = stringResource(R.string.rc22_workshop),
            cornerAction = DialogCornerAction(
                icon = painterResource(R.drawable.ic_close),
                label = stringResource(android.R.string.cancel),
                onClick = ::dismiss,
            ),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.rc22_snapshot_hint), style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(value = name, onValueChange = { name = it.take(40) },
                    label = { Text(stringResource(R.string.rc22_snapshot_name)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = readable)
                TextButton(enabled = readable && name.isNotBlank() && name.none { it.isISOControl() } &&
                    items.size < SavedAppearanceStore.LIMIT && items.none { it.name == name.trim() },
                    onClick = { perform { store.save(SavedAppearance.capture(name, requireContext(), settings)); name = "" } }) {
                    Text(stringResource(R.string.rc22_snapshot_save))
                }
                Text(stringResource(R.string.rc22_snapshot_count, items.size, SavedAppearanceStore.LIMIT))
                if (failed) Text(stringResource(R.string.rc22_snapshot_error), color = MaterialTheme.colorScheme.error)
                items.forEach { item ->
                    Text(item.name, style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.rc22_snapshot_summary, item.onlineFontSize, item.epubFontSize,
                        item.onlineWallpaper, item.cardOpacity), style = MaterialTheme.typography.bodySmall)
                    Row {
                        TextButton(enabled = readable, onClick = { pendingApply = item }) {
                            Text(stringResource(R.string.rc22_snapshot_restore))
                        }
                        TextButton(enabled = readable, onClick = { pendingRemove = item }) {
                            Text(stringResource(R.string.rc22_snapshot_delete))
                        }
                    }
                }
            }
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
