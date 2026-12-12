package io.github.hgwdwi.tsubakireader.next

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.hgwdwi.tsubakireader.next.data.MangaChapterProgress
import io.github.hgwdwi.tsubakireader.next.source.MangaChapter
import java.util.Locale

internal enum class MangaChapterReadFilter(val label: String) {
    ALL("全部"),
    UNREAD("未读"),
    IN_PROGRESS("阅读中"),
    COMPLETED("已读")
}

internal fun mangaChapterReadFilterFor(progress: MangaChapterProgress?): MangaChapterReadFilter =
    when {
        progress == null -> MangaChapterReadFilter.UNREAD
        progress.completed -> MangaChapterReadFilter.COMPLETED
        progress.pageCount > 0 -> MangaChapterReadFilter.IN_PROGRESS
        else -> MangaChapterReadFilter.UNREAD
    }

internal fun countMangaChapterReadFilters(
    chapters: List<MangaChapter>,
    progressByUrl: Map<String, MangaChapterProgress>
): Map<MangaChapterReadFilter, Int> =
    MangaChapterReadFilter.entries.associateWith { filter ->
        if (filter == MangaChapterReadFilter.ALL) chapters.size
        else chapters.count { mangaChapterReadFilterFor(progressByUrl[it.url]) == filter }
    }

internal fun filterMangaChapters(
    chapters: List<MangaChapter>,
    progressByUrl: Map<String, MangaChapterProgress>,
    query: String,
    readFilter: MangaChapterReadFilter
): List<MangaChapter> {
    val normalizedQuery = query.trim().lowercase(Locale.ROOT)
    return chapters.filter { chapter ->
        val matchesReadState = readFilter == MangaChapterReadFilter.ALL ||
            mangaChapterReadFilterFor(progressByUrl[chapter.url]) == readFilter
        val searchable = buildString {
            append(chapter.title)
            chapter.chapterNumber?.let { append(' ').append(it.toString()) }
            chapter.scanlator?.takeIf(String::isNotBlank)?.let { append(' ').append(it) }
            if (chapter.locked) append(" 锁定")
        }.lowercase(Locale.ROOT)
        matchesReadState && (normalizedQuery.isBlank() || searchable.contains(normalizedQuery))
    }
}

@Composable
internal fun MangaChapterListControls(
    query: String,
    onQueryChange: (String) -> Unit,
    selectedFilter: MangaChapterReadFilter,
    onFilterChange: (MangaChapterReadFilter) -> Unit,
    counts: Map<MangaChapterReadFilter, Int>,
    totalCount: Int,
    visibleCount: Int
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.fillMaxWidth().testTag("manga-chapter-search"),
            singleLine = true,
            label = { Text("搜索章节标题、话数或汉化组") }
        )
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            MangaChapterReadFilter.entries.forEach { filter ->
                FilterChip(
                    selected = selectedFilter == filter,
                    onClick = { onFilterChange(filter) },
                    modifier = Modifier.testTag("manga-chapter-filter-${filter.name.lowercase()}"),
                    label = { Text("${filter.label} ${counts[filter] ?: 0}") }
                )
            }
        }
        Text(
            "显示 $visibleCount / $totalCount 章",
            modifier = Modifier.testTag("manga-chapter-visible-count"),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
internal fun MangaChapterRow(
    title: String,
    metadata: String,
    progressLabel: String,
    completed: Boolean,
    offlineStatus: String?,
    offlineSaved: Boolean,
    offlineBusy: Boolean,
    offlineEnabled: Boolean,
    readStateEnabled: Boolean,
    openEnabled: Boolean,
    onOffline: () -> Unit,
    onReadState: () -> Unit,
    onOpen: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().testTag("manga-chapter-$title")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(title, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                if (metadata.isNotBlank()) {
                    Text(
                        metadata,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                Text(
                    progressLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (completed) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("manga-chapter-progress-$title"),
                    maxLines = 1,
                )
                if (!offlineStatus.isNullOrBlank() && !offlineBusy) {
                    Text(
                        offlineStatus,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            IconButton(
                onClick = onOffline,
                enabled = offlineEnabled,
                modifier = Modifier.testTag("manga-chapter-offline-$title"),
            ) {
                Icon(
                    Icons.Filled.Download,
                    contentDescription = when {
                        offlineBusy -> "离线处理中"
                        offlineSaved -> "删除离线副本"
                        else -> "下载离线"
                    },
                )
            }
            IconButton(
                onClick = onReadState,
                enabled = readStateEnabled,
                modifier = Modifier.testTag("manga-chapter-read-state-$title"),
            ) {
                Icon(
                    if (completed) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                    contentDescription = if (completed) "标为未读" else "标为已读",
                )
            }
            IconButton(
                onClick = onOpen,
                enabled = openEnabled,
                modifier = Modifier.testTag("manga-chapter-open-$title"),
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = "开始阅读")
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
    }
}
