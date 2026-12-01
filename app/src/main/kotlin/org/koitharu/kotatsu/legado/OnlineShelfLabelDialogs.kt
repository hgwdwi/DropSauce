package org.koitharu.kotatsu.legado

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.koitharu.kotatsu.R

@Composable
internal fun LabelFilterDialog(
    labels: List<String>,
    selectedLabel: String?,
    onSelect: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    val matching = remember(labels, query) { labels.filter { it.contains(query.trim(), ignoreCase = true) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tsubaki_labels_filter)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedTextField(value = query, onValueChange = { query = it.take(128) },
                    singleLine = true, label = { Text(stringResource(R.string.search)) },
                    modifier = Modifier.fillMaxWidth())
                TextButton(onClick = { onSelect(null) }, modifier = Modifier.fillMaxWidth().semantics { this.selected = selectedLabel == null }) { Text(stringResource(R.string.tsubaki_labels_all)) }
                TextButton(onClick = { onSelect("") }, modifier = Modifier.fillMaxWidth().semantics { this.selected = selectedLabel == "" }) { Text(stringResource(R.string.tsubaki_labels_none)) }
                LazyColumn(Modifier.heightIn(max = 240.dp)) {
                    items(matching, key = { it }) { label ->
                        TextButton(onClick = { onSelect(label) }, modifier = Modifier.fillMaxWidth().semantics { this.selected = selectedLabel == label }) {
                            Text(label, color = if (selectedLabel == label) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}

@Composable
internal fun LabelEditDialog(
    count: Int,
    existing: List<String>,
    draft: String,
    onDraft: (String) -> Unit,
    busy: Boolean,
    failed: Boolean,
    onAdd: () -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    val normalized = remember(draft) { runCatching { OnlineShelfLabels.normalize(draft) }.getOrNull() }
    val matching = remember(existing, draft) { existing.filter { it.contains(draft.trim(), ignoreCase = true) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tsubaki_labels_edit)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.tsubaki_labels_selected, count))
                Text(stringResource(R.string.tsubaki_labels_hint))
                OutlinedTextField(value = draft,
                    onValueChange = { onDraft(it.take(OnlineShelfLabels.MAX_LENGTH * 2)) },
                    enabled = !busy, singleLine = true,
                    isError = draft.isNotBlank() && normalized == null,
                    label = { Text(stringResource(R.string.tsubaki_labels_name)) },
                    modifier = Modifier.fillMaxWidth())
                Text(stringResource(R.string.tsubaki_labels_existing))
                LazyColumn(Modifier.heightIn(max = 144.dp)) {
                    items(matching, key = { it }) { label ->
                        TextButton(enabled = !busy, onClick = { onDraft(label) }) { Text(label) }
                    }
                }
                Text(stringResource(R.string.tsubaki_labels_backup_notice),
                    style = MaterialTheme.typography.bodySmall)
                if (failed) Text(stringResource(R.string.tsubaki_labels_error), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && normalized != null, onClick = onAdd) {
                Text(stringResource(R.string.tsubaki_labels_add))
            }
        },
        dismissButton = {
            TextButton(enabled = !busy && normalized != null && normalized in existing, onClick = onRemove) {
                Text(stringResource(R.string.tsubaki_labels_remove))
            }
            TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}

@Composable
internal fun LabelRenameDialog(
    from: String,
    count: Int,
    labels: Set<String>,
    draft: String,
    onDraft: (String) -> Unit,
    busy: Boolean,
    failed: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val target = remember(draft) { runCatching { OnlineShelfLabels.normalize(draft) }.getOrNull() }
    val merging = target != null && target != from && target in labels
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tsubaki_labels_rename)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.tsubaki_labels_rename_scope, from, count))
                OutlinedTextField(
                    value = draft, onValueChange = { onDraft(it.take(OnlineShelfLabels.MAX_LENGTH * 2)) },
                    singleLine = true, enabled = !busy, isError = target == null,
                    label = { Text(stringResource(R.string.tsubaki_labels_name)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (merging) Text(stringResource(R.string.tsubaki_labels_merge_notice))
                Text(stringResource(R.string.tsubaki_labels_rename_notice), style = MaterialTheme.typography.bodySmall)
                if (failed) Text(stringResource(R.string.tsubaki_labels_error), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && target != null && target != from, onClick = onConfirm) {
                Text(stringResource(if (merging) R.string.tsubaki_labels_merge else R.string.tsubaki_labels_rename))
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}
