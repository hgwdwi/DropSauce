package org.koitharu.kotatsu.settings.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.koitharu.kotatsu.R

@Composable
internal fun AppearancePresetPicker(onApply: (AppearancePreset, Boolean) -> Unit) {
    var pending by remember { mutableStateOf<AppearancePreset?>(null) }
    var includeReading by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.rc21_presets_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.rc21_presets_hint), style = MaterialTheme.typography.bodySmall)
            AppearancePreset.entries.forEach { preset ->
                TextButton(onClick = { includeReading = false; pending = preset }, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(preset.titleRes), style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(preset.descriptionRes), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
    pending?.let { preset ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(stringResource(preset.titleRes)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(preset.descriptionRes))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.rc21_presets_include_reading), Modifier.weight(1f))
                        Switch(checked = includeReading, onCheckedChange = { includeReading = it })
                    }
                    if (includeReading) {
                        Text(stringResource(R.string.rc21_presets_scope, preset.onlineSize, preset.epubSize,
                            preset.lineHeight, preset.wallpaperOpacity, preset.cardOpacity),
                            style = MaterialTheme.typography.bodySmall)
                    }
                    Text(stringResource(R.string.rc21_presets_preserve), style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    onApply(preset, includeReading)
                }) { Text(stringResource(R.string.rc21_presets_apply)) }
            },
            dismissButton = {
                TextButton(onClick = { pending = null }) { Text(stringResource(android.R.string.cancel)) }
            },
        )
    }
}
