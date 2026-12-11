package io.github.hgwdwi.tsubakireader.next

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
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
