package org.koitharu.kotatsu.reader.ui.epub

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import org.koitharu.kotatsu.R
import org.koitharu.kotatsu.reader.ui.ReaderActionRow
import org.koitharu.kotatsu.bookmarks.domain.Bookmark
import org.koitharu.kotatsu.bookmarks.domain.epubHighlight
import org.koitharu.kotatsu.core.ui.dialog.DialogCornerAction
import org.koitharu.kotatsu.core.ui.dialog.ExpressiveDialogCard
import org.koitharu.kotatsu.core.ui.dialog.showComposeDialog
import kotlin.math.roundToInt

internal object EpubNavigationDialog {
    fun show(
        context: Context,
        chapters: List<EpubNavigation.Chapter>,
        current: Long,
        initialPermille: Int?,
        highlights: List<Bookmark>,
        onChapter: (Long) -> Unit,
        onPosition: (Int) -> Unit,
        onHighlight: (Bookmark) -> Unit,
        onRemove: (Bookmark) -> Unit,
    ) = showComposeDialog(context) { dismiss ->
        var mode by remember { mutableIntStateOf(0) }
        var query by remember { mutableStateOf("") }
        var limit by remember { mutableIntStateOf(40) }
        var target by remember { mutableIntStateOf(initialPermille ?: 0) }
        val chapterTitles = remember(chapters) { chapters.associate { it.id to it.title } }
        ExpressiveDialogCard(
            icon = null,
            title = stringResource(R.string.tsubaki_epub_navigation),
            cornerAction = DialogCornerAction(
                icon = painterResource(R.drawable.ic_close),
                label = stringResource(android.R.string.cancel),
                onClick = dismiss,
            ),
            pinnedTopContent = {
                ReaderActionRow {
                    androidx.compose.material3.FilterChip(selected = mode == 0,
                        onClick = { mode = 0; query = ""; limit = 40 },
                        label = { Text(stringResource(R.string.tsubaki_epub_directory)) })
                    androidx.compose.material3.FilterChip(selected = mode == 1,
                        onClick = { mode = 1; query = ""; limit = 40 },
                        label = { Text(stringResource(R.string.tsubaki_epub_highlights)) })
                    androidx.compose.material3.FilterChip(selected = mode == 2,
                        onClick = { mode = 2 },
                        label = { Text(stringResource(R.string.tsubaki_epub_position)) })
                }
                if (mode != 2) OutlinedTextField(
                    value = query, onValueChange = { query = it.take(128); limit = 40 },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.search)) },
                )
            },
            content = {
                when (mode) {
                    0 -> {
                        val hits = remember(chapters, query) { EpubNavigation.filter(chapters, query) }
                        Text(stringResource(R.string.tsubaki_epub_navigation_count, hits.size),
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        hits.take(limit).forEach { hit ->
                            TextButton(onClick = { dismiss(); onChapter(hit.chapter.id) },
                                modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.weight(1f)) {
                                    Text("${hit.index + 1}. ${hit.chapter.title.ifBlank { stringResource(R.string.epub_untitled_chapter) }}",
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    if (hit.chapter.id == current) Text(stringResource(R.string.tsubaki_epub_current),
                                        style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                        if (hits.size > limit) TextButton(onClick = { limit += 40 }) {
                            Text(stringResource(R.string.tsubaki_epub_navigation_more))
                        }
                    }
                    1 -> {
                        val hits = remember(highlights, query) {
                            highlights.filter { bookmark ->
                                bookmark.epubHighlight?.text?.contains(query.trim(), ignoreCase = true) == true ||
                                    chapterTitles[bookmark.chapterId]?.contains(query.trim(), ignoreCase = true) == true
                            }
                        }
                        Text(stringResource(R.string.tsubaki_epub_navigation_count, hits.size),
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        hits.take(limit).forEach { bookmark ->
                            Column {
                                Text(chapterTitles[bookmark.chapterId].orEmpty(),
                                    style = MaterialTheme.typography.labelMedium, maxLines = 1)
                                Text(bookmark.epubHighlight?.text.orEmpty().take(240),
                                    maxLines = 3, overflow = TextOverflow.Ellipsis)
                                ReaderActionRow {
                                    TextButton(enabled = chapterTitles.containsKey(bookmark.chapterId),
                                        onClick = { dismiss(); onHighlight(bookmark) }) {
                                        Text(stringResource(R.string.tsubaki_epub_position_jump))
                                    }
                                    TextButton(onClick = { dismiss(); onRemove(bookmark) }) {
                                        Text(stringResource(R.string.remove))
                                    }
                                }
                            }
                        }
                        if (hits.size > limit) TextButton(onClick = { limit += 40 }) {
                            Text(stringResource(R.string.tsubaki_epub_navigation_more))
                        }
                    }
                    else -> {
                        if (initialPermille == null) {
                            Text(stringResource(R.string.tsubaki_epub_position_unavailable),
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        } else {
                            Text(stringResource(R.string.tsubaki_epub_position_value, target / 10, target % 10))
                            Slider(value = target.toFloat(), onValueChange = { target = it.roundToInt() },
                                valueRange = 0f..1000f, modifier = Modifier.fillMaxWidth())
                            androidx.compose.material3.Button(onClick = { dismiss(); onPosition(target) }) {
                                Text(stringResource(R.string.tsubaki_epub_position_jump))
                            }
                        }
                    }
                }
            },
        )
    }
}
