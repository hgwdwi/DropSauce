package org.koitharu.kotatsu.legado

import android.os.Bundle
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koitharu.kotatsu.R
import org.koitharu.kotatsu.core.ui.ComposeAlertDialogFragment
import org.koitharu.kotatsu.core.ui.dialog.DialogCornerAction
import org.koitharu.kotatsu.core.ui.dialog.ExpressiveDialogCard
import java.io.File

/** Explicit cached-only entry point; no automatic requests or permanent download claims. */
class OnlineNovelOfflineLibraryDialog : ComposeAlertDialogFragment() {
    private val sources by lazy { LegadoSourceStore(File(requireContext().applicationContext.filesDir, "legado")) }
    private val cacheRoot by lazy { File(requireContext().applicationContext.cacheDir, "legado-online-v1") }
    private var inventory by mutableStateOf<OnlineNovelDiskCache.LibraryInventory?>(null)
    private var busy by mutableStateOf(false)
    private var failed by mutableStateOf(false)
    private var query by mutableStateOf("")
    private var cachedOnly by mutableStateOf(true)
    private var visibleCount by mutableIntStateOf(30)
    private var clearing by mutableStateOf<OnlineNovelDiskCache.LibraryBook?>(null)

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
        inventory = withContext(Dispatchers.IO) {
            OnlineNovelDiskCache.libraryInventory(cacheRoot, sources.list())
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        query = savedInstanceState?.getString("offline_query").orEmpty().take(128)
        cachedOnly = savedInstanceState?.getBoolean("offline_cached_only", true) ?: true
        visibleCount = savedInstanceState?.getInt("offline_visible", 30)?.coerceIn(30, 512) ?: 30
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("offline_query", query)
        outState.putBoolean("offline_cached_only", cachedOnly)
        outState.putInt("offline_visible", visibleCount)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        task { refresh() }
    }

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) { task { refresh() } }
        ExpressiveDialogCard(
            icon = null,
            title = stringResource(R.string.tsubaki_online_offline_library),
            cornerAction = DialogCornerAction(
                icon = painterResource(R.drawable.ic_close),
                label = stringResource(android.R.string.cancel),
                onClick = ::dismiss,
            ),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (busy) Text(stringResource(R.string.tsubaki_legado_loading),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                if (failed) Text(stringResource(R.string.tsubaki_online_discovery_error),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                TextButton(enabled = !busy, onClick = { task { refresh() } }) {
                    Text(stringResource(R.string.tsubaki_online_shelf_reload))
                }
                val snapshot = inventory
                if (snapshot != null) {
                    val context = requireContext()
                    fun size(bytes: Long) = android.text.format.Formatter.formatFileSize(context, bytes)
                    Text(stringResource(R.string.tsubaki_online_offline_global_usage,
                        size(snapshot.totalBytes), size(snapshot.byteBudget), snapshot.totalFiles, snapshot.fileBudget))
                    Text(stringResource(R.string.tsubaki_online_offline_inventory_notice),
                        style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.tsubaki_online_offline_library_notice),
                        style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(value = query, onValueChange = {
                        query = it.take(128)
                        visibleCount = 30
                    }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.tsubaki_online_shelf_search)) })
                    TextButton(enabled = !busy, onClick = {
                        cachedOnly = !cachedOnly
                        visibleCount = 30
                    }) {
                        Text(stringResource(if (cachedOnly) R.string.tsubaki_online_offline_with_chapters
                            else R.string.tsubaki_online_offline_all_directories))
                    }
                    val matches = remember(snapshot, query, cachedOnly) {
                        snapshot.books.filter {
                            (!cachedOnly || it.cached.cachedChapters > 0) &&
                                (query.isBlank() || it.cached.title.contains(query.trim(), ignoreCase = true) ||
                                    it.source.name.contains(query.trim(), ignoreCase = true))
                        }
                    }
                    Text(stringResource(R.string.tsubaki_online_shelf_result_count, matches.size),
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    if (matches.isEmpty()) Text(stringResource(R.string.tsubaki_online_cache_empty))
                    matches.take(visibleCount).forEach { item ->
                        val cached = item.cached
                        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Text(cached.title, style = MaterialTheme.typography.titleMedium)
                            Text(item.source.name, style = MaterialTheme.typography.bodySmall)
                            Text(stringResource(R.string.tsubaki_online_offline_coverage,
                                cached.cachedChapters, cached.totalChapters, cached.imageFiles, size(cached.bytes)))
                            Row {
                                TextButton(enabled = !busy && cached.cachedChapters > 0, onClick = {
                                    task {
                                        val current = withContext(Dispatchers.IO) {
                                            val source = sources.list().singleOrNull {
                                                it == item.source && it.enabled && it.supportedSubset
                                            } ?: error("Source changed")
                                            val disk = OnlineNovelDiskCache(cacheRoot, source.url, source.original.toString())
                                            val dir = disk.peekDirectory(cached.bookUrl) ?: error("Directory evicted")
                                            check(disk.cachedChapterUrls(cached.bookUrl, dir.chapters).isNotEmpty())
                                            source
                                        }
                                        val manager = parentFragmentManager
                                        if (OnlineLibraryNavigation.canOpenReader(manager)) {
                                            OnlineNovelReaderDialog.newInstance(current,
                                                LegadoCssReader.Book(cached.title, cached.bookUrl), cachedOnly = true,
                                                expectedSourceFingerprint = OnlineNovelShelfStore.fingerprint(current))
                                                .showNow(manager, OnlineLibraryNavigation.READER_TAG)
                                        }
                                    }
                                }) { Text(stringResource(R.string.tsubaki_online_offline_open)) }
                                TextButton(enabled = !busy, onClick = { clearing = item }) {
                                    Text(stringResource(R.string.tsubaki_online_offline_clear_book))
                                }
                            }
                        }
                    }
                    if (matches.size > visibleCount) TextButton(onClick = {
                        visibleCount = (visibleCount + 30).coerceAtMost(matches.size)
                    }) { Text(stringResource(R.string.tsubaki_online_offline_more)) }
                }
            }
        }
        clearing?.let { item ->
            AlertDialog(
                onDismissRequest = { clearing = null },
                title = { Text(stringResource(R.string.tsubaki_online_offline_clear_book)) },
                text = { Text(stringResource(R.string.tsubaki_online_offline_clear_book_confirm, item.cached.title)) },
                confirmButton = {
                    TextButton(enabled = !busy, onClick = {
                        clearing = null
                        task {
                            val result = withContext(Dispatchers.IO) {
                                val current = sources.list().singleOrNull { it == item.source } ?: error("Source changed")
                                OnlineNovelDiskCache(cacheRoot, current.url, current.original.toString())
                                    .clearBook(item.cached.bookUrl)
                            }
                            refresh()
                            check(result)
                        }
                    }) { Text(stringResource(android.R.string.ok)) }
                },
                dismissButton = {
                    TextButton(onClick = { clearing = null }) { Text(stringResource(android.R.string.cancel)) }
                },
            )
        }
    }
}
