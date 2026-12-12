package io.github.hgwdwi.tsubakireader.next

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Divider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.hgwdwi.tsubakireader.next.source.MangaDiscoveryMode
import io.github.hgwdwi.tsubakireader.next.source.MangaSourceFilterDescriptor
import io.github.hgwdwi.tsubakireader.next.source.MangaSourceFilterKind

@Composable
internal fun MangaDiscoveryModeSelector(
    mode: MangaDiscoveryMode,
    onModeChange: (MangaDiscoveryMode) -> Unit
) {
    val modes = MangaDiscoveryMode.entries
    TabRow(
        selectedTabIndex = modes.indexOf(mode).coerceAtLeast(0),
        modifier = Modifier.fillMaxWidth().testTag("manga-discovery-tabs")
    ) {
        modes.forEach { option ->
            Tab(
                selected = mode == option,
                onClick = { onModeChange(option) },
                text = {
                    Text(
                        when (option) {
                            MangaDiscoveryMode.SEARCH -> "搜索"
                            MangaDiscoveryMode.POPULAR -> "热门"
                            MangaDiscoveryMode.LATEST -> "最新"
                        }
                    )
                },
                modifier = Modifier.testTag(
                    when (option) {
                        MangaDiscoveryMode.SEARCH -> "manga-discovery-search"
                        MangaDiscoveryMode.POPULAR -> "manga-discovery-popular"
                        MangaDiscoveryMode.LATEST -> "manga-discovery-latest"
                    }
                )
            )
        }
    }
}

@Composable
internal fun MangaSourceFilterDialog(
    filters: List<MangaSourceFilterDescriptor>,
    values: Map<Int, String>,
    onValueChange: (Int, String) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
    onApply: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("分类与标签筛选") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                filters.forEach { filter ->
                    val current = values[filter.index] ?: filter.initialValue
                    when (filter.kind) {
                        MangaSourceFilterKind.HEADER -> Text(
                            filter.name,
                            style = MaterialTheme.typography.titleSmall
                        )
                        MangaSourceFilterKind.SEPARATOR -> Divider()
                        MangaSourceFilterKind.SELECT -> {
                            var expanded by remember(filter.index) { mutableStateOf(false) }
                            val selected = current.toIntOrNull() ?: 0
                            Column {
                                Text(filter.name, style = MaterialTheme.typography.labelLarge)
                                TextButton(
                                    onClick = { expanded = true },
                                    enabled = filter.options.isNotEmpty(),
                                    modifier = Modifier.testTag("manga-filter-select-${filter.index}")
                                ) {
                                    Text(filter.options.getOrNull(selected) ?: "请选择")
                                }
                                DropdownMenu(
                                    expanded = expanded,
                                    onDismissRequest = { expanded = false }
                                ) {
                                    filter.options.forEachIndexed { index, option ->
                                        DropdownMenuItem(
                                            text = { Text(option) },
                                            onClick = {
                                                onValueChange(filter.index, index.toString())
                                                expanded = false
                                            }
                                        )
                                    }
                                }
                            }
                        }
                        MangaSourceFilterKind.MULTI_SELECT -> {
                            val selected = current.split(',')
                                .mapNotNull { it.trim().toIntOrNull() }
                                .toSet()
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(filter.name, style = MaterialTheme.typography.labelLarge)
                                filter.options.forEachIndexed { index, option ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Checkbox(
                                            checked = index in selected,
                                            onCheckedChange = { checked ->
                                                val next = if (checked) selected + index else selected - index
                                                onValueChange(filter.index, next.sorted().joinToString(","))
                                            },
                                            modifier = Modifier.testTag("manga-filter-multi-${filter.index}-$index")
                                        )
                                        Text(option)
                                    }
                                }
                            }
                        }
                        MangaSourceFilterKind.TEXT -> TextField(
                            value = current,
                            onValueChange = { onValueChange(filter.index, it) },
                            label = { Text(filter.name) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("manga-filter-text-${filter.index}")
                        )
                        MangaSourceFilterKind.CHECKBOX -> Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = current.toBooleanStrictOrNull() ?: false,
                                onCheckedChange = { onValueChange(filter.index, it.toString()) },
                                modifier = Modifier.testTag("manga-filter-checkbox-${filter.index}")
                            )
                            Text(filter.name)
                        }
                        MangaSourceFilterKind.TRISTATE -> {
                            val state = current.toIntOrNull()?.coerceIn(0, 2) ?: 0
                            TextButton(
                                onClick = { onValueChange(filter.index, ((state + 1) % 3).toString()) },
                                modifier = Modifier.testTag("manga-filter-tristate-${filter.index}")
                            ) {
                                Text(filter.name + "：" + filter.options.getOrElse(state) { "不限" })
                            }
                        }
                        MangaSourceFilterKind.SORT -> {
                            var expanded by remember(filter.index) { mutableStateOf(false) }
                            val parts = current.split('|', limit = 2)
                            val selected = parts.firstOrNull()?.toIntOrNull() ?: -1
                            val ascending = parts.getOrNull(1)?.toBooleanStrictOrNull() ?: true
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                TextButton(
                                    onClick = { expanded = true },
                                    enabled = filter.options.isNotEmpty(),
                                    modifier = Modifier.testTag("manga-filter-sort-${filter.index}")
                                ) {
                                    Text(filter.name + "：" + (filter.options.getOrNull(selected) ?: "默认"))
                                }
                                TextButton(
                                    onClick = {
                                        val index = selected.coerceAtLeast(0)
                                        onValueChange(filter.index, "$index|${!ascending}")
                                    },
                                    enabled = selected >= 0,
                                    modifier = Modifier.testTag("manga-filter-sort-direction-${filter.index}")
                                ) {
                                    Text(if (ascending) "升序" else "降序")
                                }
                            }
                            DropdownMenu(
                                expanded = expanded,
                                onDismissRequest = { expanded = false }
                            ) {
                                filter.options.forEachIndexed { index, option ->
                                    DropdownMenuItem(
                                        text = { Text(option) },
                                        onClick = {
                                            onValueChange(filter.index, "$index|$ascending")
                                            expanded = false
                                        }
                                    )
                                }
                            }
                        }
                        MangaSourceFilterKind.UNSUPPORTED -> Text(
                            filter.name + "：此来源筛选类型暂不支持，已跳过",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onApply, modifier = Modifier.testTag("manga-filter-apply")) {
                Text("应用并搜索")
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onReset, modifier = Modifier.testTag("manga-filter-reset")) {
                    Text("重置")
                }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        }
    )
}
