package org.koitharu.kotatsu.legado

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koitharu.kotatsu.R
import org.koitharu.kotatsu.core.ui.ComposeAlertDialogFragment
import org.koitharu.kotatsu.core.ui.dialog.DialogCornerAction
import org.koitharu.kotatsu.core.ui.dialog.ExpressiveDialogCard
import java.io.File
import java.text.DateFormat
import java.util.Date

/** Independent shelf entry point, reusable from the main library. */
class OnlineNovelShelfDialog : ComposeAlertDialogFragment() {
    private val root by lazy { File(requireContext().applicationContext.filesDir, "legado") }
    private val shelf by lazy { OnlineNovelShelfStore(root) }
    private val sources by lazy { LegadoSourceStore(root) }
    private val progress by lazy { OnlineNovelProgressStore(requireContext()) }
    private val cacheRoot by lazy { File(requireContext().applicationContext.cacheDir, "legado-online-v1") }
    private data class Item(
        val entry: OnlineNovelShelfStore.Entry,
        val sourceName: String?,
        val record: OnlineNovelProgressStore.Record?,
        val chapter: ChapterLocation?,
    )
    private data class ChapterLocation(val number: Int, val total: Int, val title: String)
    private val readerCallbacks = object : FragmentManager.FragmentLifecycleCallbacks() {
        override fun onFragmentDetached(fm: FragmentManager, f: Fragment) {
            if (f is OnlineNovelReaderDialog) task { refresh() }
        }
    }

    override fun onStart() {
        super.onStart()
        parentFragmentManager.registerFragmentLifecycleCallbacks(readerCallbacks, false)
    }

    override fun onStop() {
        parentFragmentManager.unregisterFragmentLifecycleCallbacks(readerCallbacks)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        task { refresh() }
    }
    private var entries by mutableStateOf<List<Item>?>(null)
    private var visibleCount by mutableIntStateOf(30)
    private var busy by mutableStateOf(false)
    private var failed by mutableStateOf(false)

    private fun task(action: suspend () -> Unit) {
        if (busy || view == null) return
        busy = true
        failed = false
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
            } finally {
                busy = false
            }
        }
    }

    private suspend fun refresh() {
        entries = withContext(Dispatchers.IO) {
            val registered = sources.list()
            shelf.list().map { entry ->
                val source = shelf.resolve(entry, registered)
                val record = progress.loadRecord(entry.sourceUrl, entry.bookUrl)
                val directory = if (source != null && record != null) {
                    OnlineNovelDiskCache(cacheRoot, source.url, source.original.toString())
                        .peekDirectory(entry.bookUrl)
                } else null
                val index = directory?.chapters?.indexOfFirst { it.url == record?.position?.chapterUrl } ?: -1
                val location = if (directory != null && index >= 0) {
                    ChapterLocation(index + 1, directory.chapters.size, directory.chapters[index].title)
                } else null
                Item(entry, source?.name, record, location)
            }.sortedWith(compareByDescending<Item> { it.record?.updatedAt ?: 0L }
                .thenByDescending { it.entry.addedAt }
                .thenBy { it.entry.title })
        }
    }

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) { task { refresh() } }
        ExpressiveDialogCard(
            icon = null,
            title = stringResource(R.string.tsubaki_online_shelf),
            cornerAction = DialogCornerAction(
                icon = painterResource(R.drawable.ic_close),
                label = stringResource(android.R.string.cancel),
                onClick = ::dismiss,
            ),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (busy) Text(stringResource(R.string.tsubaki_legado_loading))
                if (failed) {
                    Text(stringResource(R.string.tsubaki_online_shelf_error), color = MaterialTheme.colorScheme.error)
                    TextButton(enabled = !busy, onClick = { task { refresh() } }) {
                        Text(stringResource(R.string.tsubaki_online_retry))
                    }
                }
                TextButton(enabled = !busy, onClick = { task { refresh() } }) {
                    Text(stringResource(R.string.tsubaki_online_shelf_reload))
                }
                val items = entries
                if (items != null && items.isEmpty()) Text(stringResource(R.string.tsubaki_online_shelf_empty))
                items.orEmpty().take(visibleCount).forEach { item ->
                    val entry = item.entry
                    Surface(shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text(entry.title, style = MaterialTheme.typography.titleMedium)
                            entry.author?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                            if (item.sourceName == null) {
                                Text(stringResource(R.string.tsubaki_online_shelf_unavailable),
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall)
                            } else {
                                Text(item.sourceName, style = MaterialTheme.typography.bodySmall)
                            }
                            val record = item.record
                            val chapter = item.chapter
                            if (record == null) {
                                Text(stringResource(R.string.tsubaki_online_shelf_unread),
                                    style = MaterialTheme.typography.bodySmall)
                            } else {
                                if (chapter != null) {
                                    Text(stringResource(R.string.tsubaki_online_shelf_chapter, chapter.number, chapter.total),
                                        style = MaterialTheme.typography.bodySmall)
                                    Text(chapter.title, style = MaterialTheme.typography.bodySmall)
                                } else {
                                    Text(stringResource(R.string.tsubaki_online_shelf_checkpoint),
                                        style = MaterialTheme.typography.bodySmall)
                                }
                                record.updatedAt?.let { updated ->
                                    Text(stringResource(R.string.tsubaki_online_shelf_last_read,
                                        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(updated))),
                                        style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            Row {
                                TextButton(enabled = !busy && item.sourceName != null, onClick = {
                                    task {
                                        val source = withContext(Dispatchers.IO) {
                                            shelf.resolve(entry, sources.list())
                                        }
                                        if (source == null) {
                                            refresh()
                                        } else if (!parentFragmentManager.isStateSaved && parentFragmentManager.findFragmentByTag("online-novel-reader") == null) {
                                            OnlineNovelReaderDialog.newInstance(source, entry.seed(),
                                                expectedSourceFingerprint = entry.sourceFingerprint)
                                                .showNow(parentFragmentManager, "online-novel-reader")
                                        }
                                    }
                                }) { Text(stringResource(if (record != null) R.string.tsubaki_online_shelf_continue else R.string.tsubaki_online_read)) }
                                TextButton(enabled = !busy, onClick = {
                                    task {
                                        withContext(Dispatchers.IO) { shelf.remove(entry.sourceUrl, entry.bookUrl) }
                                        refresh()
                                    }
                                }) { Text(stringResource(R.string.tsubaki_online_shelf_remove)) }
                            }
                        }
                    }
                }
                val remaining = (items?.size ?: 0) - visibleCount
                if (remaining > 0) TextButton(enabled = !busy, onClick = { visibleCount += 30 }) {
                    Text(stringResource(R.string.tsubaki_legado_show_more, remaining))
                }
            }
        }
    }
}
