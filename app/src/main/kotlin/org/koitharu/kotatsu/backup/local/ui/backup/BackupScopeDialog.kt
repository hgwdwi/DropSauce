package org.koitharu.kotatsu.backup.local.ui.backup

import android.content.Context
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import org.koitharu.kotatsu.R
import org.koitharu.kotatsu.backup.local.domain.BackupScope
import org.koitharu.kotatsu.backup.local.domain.BackupSection
import org.koitharu.kotatsu.core.ui.dialog.DialogCornerAction
import org.koitharu.kotatsu.core.ui.dialog.ExpressiveDialogCard
import org.koitharu.kotatsu.core.ui.dialog.ExpressivePillButton
import org.koitharu.kotatsu.core.ui.dialog.showComposeDialog

internal object BackupScopeDialog {
    fun show(context: Context, counts: Map<BackupSection, Int>,
             onConfirm: (Set<BackupSection>) -> Unit) = showComposeDialog(context) { dismiss ->
        var selected by remember { mutableStateOf(BackupScope.default) }
        ExpressiveDialogCard(
            icon = painterResource(R.drawable.ic_backup_restore),
            title = stringResource(R.string.tsubaki_backup_scope),
            cornerAction = DialogCornerAction(
                icon = painterResource(R.drawable.ic_close),
                label = stringResource(android.R.string.cancel),
                onClick = dismiss,
            ),
            pinnedTopContent = {
                Text(stringResource(R.string.tsubaki_backup_selected, selected.size, BackupScope.selectable.size),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                Row {
                    TextButton(onClick = { selected = BackupScope.default }) {
                        Text(stringResource(R.string.tsubaki_backup_default))
                    }
                    TextButton(onClick = { selected = emptySet() }) {
                        Text(stringResource(R.string.tsubaki_backup_clear))
                    }
                }
            },
            footer = {
                ExpressivePillButton(text = stringResource(R.string.create_backup),
                    icon = painterResource(R.drawable.ic_backup_restore), primary = true,
                    enabled = selected.isNotEmpty()) {
                    val scope = BackupScope.normalize(selected)
                    dismiss()
                    onConfirm(scope)
                }
            },
        ) {
            Text(stringResource(R.string.tsubaki_backup_metadata_notice),
                style = MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.tsubaki_backup_dependencies),
                style = MaterialTheme.typography.bodySmall)
            for (section in BackupScope.selectable) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = section in selected,
                        onCheckedChange = { selected = BackupScope.toggle(selected, section) })
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(section.titleResId))
                        counts[section]?.let {
                            Text(stringResource(R.string.tsubaki_backup_record_count, it),
                                style = MaterialTheme.typography.labelMedium)
                        }
                        if (section == BackupSection.LEGADO_LIBRARY) Text(
                            stringResource(R.string.tsubaki_backup_legado_notice),
                            style = MaterialTheme.typography.bodySmall)
                        if (section == BackupSection.SETTINGS) Text(
                            stringResource(R.string.tsubaki_backup_settings_notice),
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Text(stringResource(R.string.tsubaki_backup_source_excluded),
                style = MaterialTheme.typography.bodySmall)
        }
    }
}
