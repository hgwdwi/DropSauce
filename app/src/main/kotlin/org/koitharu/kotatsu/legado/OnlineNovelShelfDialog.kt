package org.koitharu.kotatsu.legado

import android.os.Bundle
import android.graphics.Bitmap
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.ui.Alignment
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Checkbox
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Button
import androidx.compose.runtime.key
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.dimensionResource
import org.koitharu.kotatsu.core.ui.dialog.LibrarySectionHeader
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.koitharu.kotatsu.R
import org.koitharu.kotatsu.core.ui.ComposeAlertDialogFragment
import org.koitharu.kotatsu.core.ui.dialog.DialogCornerAction
import org.koitharu.kotatsu.core.ui.dialog.ExpressiveDialogCard
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.time.ZoneId

/** Independent shelf entry point, reusable from the main library. */
class OnlineNovelShelfDialog : ComposeAlertDialogFragment() {
    private val wallpaperStore by lazy { OnlineReaderWallpaperStore(requireContext(), OnlineReaderWallpaperStore.Scope.ONLINE_SHELF) }
    private var wallpaper by mutableStateOf<Bitmap?>(null)
    private var appearance by mutableStateOf(OnlineShelfAppearance())
    private var appearanceOpen by mutableStateOf(false)
    private var wallpaperBusy by mutableStateOf(false)
    private var wallpaperFailed by mutableStateOf(false)
    private val wallpaperPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) wallpaperTask { wallpaperStore.importImage(uri) }
    }

    private fun wallpaperTask(action: () -> Bitmap?) {
        if (wallpaperBusy || view == null) return
        wallpaperBusy = true
        wallpaperFailed = false
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                wallpaper = withContext(Dispatchers.IO) { action() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                wallpaperFailed = true
            } finally {
                wallpaperBusy = false
            }
        }
    }

    private fun changeAppearance(value: OnlineShelfAppearance) {
        appearance = value.normalized()
        appearance.save(requireContext())
    }

    @Composable
    private fun AppearanceDialog() {
        AlertDialog(
            onDismissRequest = { appearanceOpen = false },
            title = { Text(stringResource(R.string.rc21_shelf_appearance)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.rc21_online_shelf_hint), style = MaterialTheme.typography.bodySmall)
                    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surface) {
                        Box(Modifier.fillMaxWidth().height(128.dp), contentAlignment = Alignment.Center) {
                            OnlineReaderWallpaper(wallpaper, appearance.wallpaperOpacity, Modifier.matchParentSize(), OnlineReaderWallpaperStore.Scope.ONLINE_SHELF)
                            Surface(shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = appearance.effectiveCardAlpha(wallpaper != null)),
                                contentColor = MaterialTheme.colorScheme.onSurface) {
                                Text(stringResource(R.string.rc21_online_shelf_preview), Modifier.padding(16.dp))
                            }
                        }
                    }
                    Row {
                        TextButton(enabled = !wallpaperBusy, onClick = { wallpaperPicker.launch("image/*") }) {
                            Text(stringResource(R.string.rc21_wallpaper_choose))
                        }
                        TextButton(enabled = !wallpaperBusy && (wallpaper != null || wallpaperFailed),
                            onClick = { wallpaperTask { wallpaperStore.clear(); null } }) {
                            Text(stringResource(R.string.rc21_wallpaper_clear))
                        }
                    }
                    if (wallpaperBusy) Text(stringResource(R.string.tsubaki_legado_loading))
                    if (wallpaperFailed) Text(stringResource(R.string.rc21_wallpaper_error), color = MaterialTheme.colorScheme.error)
                    if (wallpaper != null) {
                        Text(stringResource(R.string.rc21_wallpaper_opacity, appearance.wallpaperOpacity))
                        Slider(value = appearance.wallpaperOpacity.toFloat(), valueRange = 0f..15f,
                            onValueChange = { changeAppearance(appearance.copy(wallpaperOpacity = it.roundToInt())) })
                        Text(stringResource(R.string.rc21_card_opacity, appearance.cardOpacity))
                        Slider(value = appearance.cardOpacity.toFloat(), valueRange = 85f..100f,
                            enabled = appearance.wallpaperOpacity != 0,
                            onValueChange = { changeAppearance(appearance.copy(cardOpacity = it.roundToInt())) })
                    }
                }
            },
            confirmButton = { TextButton(onClick = { appearanceOpen = false }) { Text(stringResource(android.R.string.ok)) } },
        )
    }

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
        val resumeCache: OnlineNovelShelfQuery.CacheEvidence,
    )
    private fun Item.metadata() = OnlineNovelShelfQuery.Metadata(entry, sourceName, record != null, record?.updatedAt, resumeCache)

    private data class ChapterLocation(val number: Int, val total: Int, val title: String, val volume: String? = null)
    private val readerCallbacks = object : FragmentManager.FragmentLifecycleCallbacks() {
        override fun onFragmentDetached(fm: FragmentManager, f: Fragment) {
            if (f is OnlineNovelReaderDialog || f is LegadoSourcesDialog || f is OnlineNovelOfflineLibraryDialog) task { refresh() }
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
    private var query by mutableStateOf("")
    private var status by mutableStateOf(OnlineNovelShelfQuery.Status.ALL)
    private var sort by mutableStateOf(OnlineNovelShelfQuery.Sort.RECENT)
    private var groupFilter by mutableStateOf<String?>(null)
    private var labelFilter by mutableStateOf<String?>(null)
    private var cacheFilter by mutableStateOf(OnlineNovelShelfQuery.CacheFilter.ALL)
    private var labelFilterVisible by mutableStateOf(false)
    private var labelEditSnapshot by mutableStateOf<Set<OnlineNovelShelfStore.Entry>>(emptySet())
    private var labelDraft by mutableStateOf("")
    private data class RenameRequest(val from: String, val affected: Set<OnlineNovelShelfStore.Entry>, val labels: Set<String>)
    private var renameRequest by mutableStateOf<RenameRequest?>(null)
    private var renameDraft by mutableStateOf("")
    private var smartCollection by mutableStateOf(OnlineSmartShelf.Collection.ALL)
    private var smartClock by mutableStateOf(System.currentTimeMillis() to ZoneId.systemDefault())
    private var editingGroup by mutableStateOf<OnlineNovelShelfStore.Entry?>(null)
    private var groupDraft by mutableStateOf("")
    private var groupError by mutableStateOf(false)
    private var filtersExpanded by mutableStateOf(false)
    private var removing by mutableStateOf<OnlineNovelShelfStore.Entry?>(null)
    private var selecting by mutableStateOf(false)
    private var editionAnchor by mutableStateOf<OnlineNovelShelfStore.Entry?>(null)
    private var selectedEntries by mutableStateOf<Set<OnlineNovelShelfStore.Entry>>(emptySet())
    private var batchAction by mutableStateOf<BatchAction?>(null)
    private var batchSnapshot by mutableStateOf<Set<OnlineNovelShelfStore.Entry>>(emptySet())
    private var batchGroup by mutableStateOf("")
    private enum class BatchAction { GROUP, REMOVE }

    private fun clearSelection() {
        selecting = false
        selectedEntries = emptySet()
    }

    private fun prepareLabelEdit(snapshot: Set<OnlineNovelShelfStore.Entry>) {
        if (busy || snapshot.isEmpty()) return
        labelDraft = ""
        failed = false
        labelEditSnapshot = snapshot.toSet()
    }

    private fun applyLabelEdit(add: Boolean) {
        if (busy || labelEditSnapshot.isEmpty()) return
        val snapshot = labelEditSnapshot
        val label = labelDraft
        task {
            val success = withContext(Dispatchers.IO) { shelf.editLabelBatch(snapshot, label, add) }
            if (success) {
                labelEditSnapshot = emptySet()
                clearSelection()
                refresh()
            } else {
                refresh()
                labelEditSnapshot = emptySet()
                failed = true
            }
        }
    }

    private fun prepareRename(label: String) {
        if (busy || selecting || label.isEmpty()) return
        val snapshot = entries.orEmpty().map { it.entry }
        val affected = snapshot.filter { label in it.labels }.toSet()
        if (affected.isEmpty()) return
        renameDraft = label
        failed = false
        renameRequest = RenameRequest(label, affected, snapshot.flatMap { it.labels }.toSet())
    }

    private fun applyRename() {
        val request = renameRequest ?: return
        val target = runCatching { OnlineShelfLabels.normalize(renameDraft) }.getOrNull() ?: return
        if (busy || target == request.from) return
        task {
            val success = withContext(Dispatchers.IO) { shelf.renameLabel(request.from, target, request.affected, target in request.labels) }
            if (success) {
                if (labelFilter == request.from) labelFilter = target
                renameRequest = null
                visibleCount = 30
                refresh()
            } else {
                renameRequest = null
                refresh()
                failed = true
            }
        }
    }

    private fun prepareBatch(action: BatchAction) {
        if (busy || selectedEntries.isEmpty()) return
        batchSnapshot = selectedEntries.toSet()
        batchGroup = ""
        failed = false
        batchAction = action
    }
    private var replacing by mutableStateOf<Item?>(null)
    private var replacementSources by mutableStateOf<List<LegadoSourcePreflight.Inspection>>(emptyList())
    private var replacementSelection by mutableStateOf<Set<String>>(emptySet())
    private var replacementQuery by mutableStateOf("")
    private var replacementVisible by mutableIntStateOf(30)
    private var replacementReport by mutableStateOf<LegadoBatchSearch.Result?>(null)
    private var confirming by mutableStateOf<OnlineNovelSourceReplacement.Candidate?>(null)
    private var replacementPreview by mutableStateOf<OnlineNovelChapterMatch.Result?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        appearance = OnlineShelfAppearance.load(requireContext())
        query = arguments?.getString(ARG_INITIAL_QUERY).orEmpty().take(128)
        savedInstanceState?.let { saved ->
            filtersExpanded = saved.getBoolean("shelf_filters_expanded")
            query = saved.getString("shelf_query").orEmpty().take(128)
            status = saved.getString("shelf_status")?.let {
                runCatching { OnlineNovelShelfQuery.Status.valueOf(it) }.getOrNull()
            } ?: OnlineNovelShelfQuery.Status.ALL
            sort = saved.getString("shelf_sort")?.let {
                runCatching { OnlineNovelShelfQuery.Sort.valueOf(it) }.getOrNull()
            } ?: OnlineNovelShelfQuery.Sort.RECENT
            cacheFilter = saved.getString("rc30_resume_cache_filter")?.let {
                runCatching { OnlineNovelShelfQuery.CacheFilter.valueOf(it) }.getOrNull()
            } ?: OnlineNovelShelfQuery.CacheFilter.ALL
            groupFilter = saved.getString("shelf_group")?.take(OnlineNovelShelfStore.MAX_GROUP)
            labelFilter = saved.getString("shelf_label")?.let { value ->
                if (value.isEmpty()) "" else runCatching { OnlineShelfLabels.normalize(value) }.getOrNull()
            }
            smartCollection = saved.getString("shelf_smart_collection")?.let {
                runCatching { OnlineSmartShelf.Collection.valueOf(it) }.getOrNull()
            } ?: OnlineSmartShelf.Collection.ALL
            visibleCount = saved.getInt("shelf_count", 30).coerceIn(30, 210)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("shelf_filters_expanded", filtersExpanded)
        outState.putString("shelf_query", query)
        outState.putString("shelf_status", status.name)
        outState.putString("shelf_sort", sort.name)
        outState.putString("shelf_group", groupFilter)
        outState.putString("rc30_resume_cache_filter", cacheFilter.name)
        outState.putString("shelf_smart_collection", smartCollection.name)
        outState.putString("shelf_label", labelFilter)
        outState.putInt("shelf_count", visibleCount)
        super.onSaveInstanceState(outState)
    }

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
            val saved = shelf.list()
            val resolved = shelf.resolveSnapshot(saved, sources.list())
            saved.mapIndexed { index, entry ->
                val source = resolved[index]
                val record = progress.loadRecord(entry.sourceUrl, entry.bookUrl)
                val disk = if (source != null && record != null) {
                    OnlineNovelDiskCache(cacheRoot, source.url, source.original.toString())
                } else null
                val directory = disk?.peekDirectory(entry.bookUrl)
                val index = directory?.chapters?.indexOfFirst { it.url == record?.position?.chapterUrl } ?: -1
                val location = if (directory != null && index >= 0) {
                    ChapterLocation(index + 1, directory.chapters.size, directory.chapters[index].title,
                        directory.chapters[index].volumeTitle)
                } else null
                // Only inspect the exact saved chapter under the current source configuration.
                // File-size evidence is not proof that the body parses or all images are offline.
                val resumeCache = if (disk != null && directory != null && index >= 0) {
                    if (disk.cachedChapterUrls(entry.bookUrl, listOf(directory.chapters[index])).isNotEmpty())
                        OnlineNovelShelfQuery.CacheEvidence.PRESENT
                    else OnlineNovelShelfQuery.CacheEvidence.ABSENT
                } else OnlineNovelShelfQuery.CacheEvidence.UNKNOWN
                Item(entry, source?.name, record, location, resumeCache)
            }
        }
        smartClock = System.currentTimeMillis() to ZoneId.systemDefault()
        val currentLabel = labelFilter
        if (!currentLabel.isNullOrEmpty() && entries.orEmpty().none { currentLabel in it.entry.labels }) {
            labelFilter = null
            visibleCount = 30
        }
        // Never silently replace a selected snapshot with a changed record.
        selectedEntries = selectedEntries.intersect(entries.orEmpty().map { it.entry }.toSet())
        if (!groupFilter.isNullOrEmpty() && entries.orEmpty().none { it.entry.group == groupFilter }) {
            groupFilter = null
            visibleCount = 30
        }
    }

    @Composable
    private fun SavedEditionsDialog(anchor: OnlineNovelShelfStore.Entry) {
        val snapshot = entries.orEmpty()
        val current = snapshot.firstOrNull { it.entry == anchor }
        val candidates = remember(snapshot, anchor) {
            if (current == null) emptyList() else OnlineNovelSavedEditions.match(anchor, snapshot.map { it.entry })
        }
        val byEntry = remember(snapshot) { snapshot.associateBy { it.entry } }
        var limit by remember(anchor) { mutableIntStateOf(20) }
        AlertDialog(
            onDismissRequest = { editionAnchor = null },
            title = { Text(stringResource(R.string.rc30_saved_editions)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(anchor.title, style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.rc30_editions_notice), style = MaterialTheme.typography.bodySmall)
                    if (current == null) {
                        Text(stringResource(R.string.rc30_editions_stale))
                    } else if (candidates.isEmpty()) {
                        Text(stringResource(R.string.rc30_editions_empty))
                    } else {
                        Text(stringResource(R.string.rc30_editions_count, candidates.size))
                        candidates.take(limit).forEach { candidate ->
                            val item = byEntry[candidate.entry]
                            if (item != null) {
                                Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
                                    color = MaterialTheme.colorScheme.surfaceVariant) {
                                    Column(Modifier.padding(10.dp)) {
                                        Text(candidate.entry.title, style = MaterialTheme.typography.titleSmall)
                                        candidate.entry.author?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                                        Text(item.sourceName ?: stringResource(R.string.tsubaki_online_shelf_status_invalid),
                                            style = MaterialTheme.typography.bodySmall)
                                        Text(stringResource(when (candidate.evidence) {
                                            OnlineNovelSavedEditions.Evidence.TITLE_AND_AUTHOR -> R.string.rc30_editions_title_author
                                            OnlineNovelSavedEditions.Evidence.TITLE_ONLY -> R.string.rc30_editions_title_only
                                            OnlineNovelSavedEditions.Evidence.AUTHOR_CONFLICT -> R.string.rc30_editions_author_conflict
                                        }), color = if (candidate.evidence == OnlineNovelSavedEditions.Evidence.AUTHOR_CONFLICT)
                                            MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                                        item.chapter?.let { chapter ->
                                            Text(stringResource(R.string.tsubaki_online_shelf_chapter, chapter.number, chapter.total))
                                            Text(chapter.title, style = MaterialTheme.typography.bodySmall)
                                        } ?: Text(stringResource(if (item.record == null)
                                            R.string.tsubaki_online_shelf_unread else R.string.tsubaki_online_shelf_checkpoint))
                                        TextButton(enabled = !busy && item.sourceName != null, onClick = {
                                            editionAnchor = null
                                            openEntry(candidate.entry)
                                        }) {
                                            Text(stringResource(if (item.record != null) R.string.tsubaki_online_shelf_continue
                                                else R.string.tsubaki_online_read))
                                        }
                                    }
                                }
                            }
                        }
                        if (candidates.size > limit) TextButton(onClick = {
                            limit = (limit + 20).coerceAtMost(candidates.size)
                        }) { Text(stringResource(R.string.tsubaki_legado_show_more, candidates.size - limit)) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { editionAnchor = null }) { Text(stringResource(android.R.string.ok)) } },
        )
    }

    private fun openEntry(entry: OnlineNovelShelfStore.Entry) {
        task {
            val source = withContext(Dispatchers.IO) {
                if (shelf.list().contains(entry)) shelf.resolve(entry, sources.list()) else null
            }
            if (source == null) {
                refresh()
                failed = true
            } else if (OnlineLibraryNavigation.canOpenReader(parentFragmentManager)) {
                OnlineNovelReaderDialog.newInstance(source, entry.seed(),
                    expectedSourceFingerprint = entry.sourceFingerprint)
                    .showNow(parentFragmentManager, OnlineLibraryNavigation.READER_TAG)
            }
        }
    }

    @Composable
    private fun smartLabel(collection: OnlineSmartShelf.Collection): String = stringResource(when (collection) {
        OnlineSmartShelf.Collection.ALL -> R.string.tsubaki_smart_all
        OnlineSmartShelf.Collection.CONTINUE -> R.string.tsubaki_smart_continue
        OnlineSmartShelf.Collection.NOT_STARTED -> R.string.tsubaki_smart_no_position
        OnlineSmartShelf.Collection.RECENT_7_DAYS -> R.string.tsubaki_smart_recent
        OnlineSmartShelf.Collection.ADDED_7_DAYS -> R.string.tsubaki_smart_added
        OnlineSmartShelf.Collection.UNGROUPED -> R.string.tsubaki_smart_ungrouped
        OnlineSmartShelf.Collection.SOURCE_UNAVAILABLE -> R.string.tsubaki_smart_unavailable
    })

    @Composable
    private fun <T> Choice(selected: T, options: List<Pair<T, String>>, onSelect: (T) -> Unit) {
        var expanded by remember { mutableStateOf(false) }
        Box {
            TextButton(enabled = !busy, onClick = { expanded = true }) {
                Text(options.firstOrNull { it.first == selected }?.second.orEmpty())
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { (value, label) ->
                    DropdownMenuItem(text = { Text(label) }, onClick = {
                        expanded = false
                        onSelect(value)
                        visibleCount = 30
                    })
                }
            }
        }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    override fun Content() {
        LaunchedEffect(Unit) { task { refresh() } }
        LaunchedEffect(Unit) { wallpaperTask { wallpaperStore.load() } }
        ExpressiveDialogCard(
            icon = null,
            title = stringResource(R.string.tsubaki_online_shelf),
            cornerAction = DialogCornerAction(
                icon = painterResource(R.drawable.ic_close),
                label = stringResource(android.R.string.cancel),
                onClick = ::dismiss,
            ),
        ) {
            Box(Modifier.fillMaxWidth()) {
            if (replacing == null) OnlineReaderWallpaper(wallpaper, appearance.wallpaperOpacity, Modifier.matchParentSize(), OnlineReaderWallpaperStore.Scope.ONLINE_SHELF)
            Column(verticalArrangement = Arrangement.spacedBy(dimensionResource(R.dimen.library_space_related))) {
                if (busy) Text(stringResource(R.string.tsubaki_legado_loading),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                if (failed) {
                    Text(stringResource(R.string.tsubaki_online_shelf_error), color = MaterialTheme.colorScheme.error)
                    TextButton(enabled = !busy, onClick = { task { refresh() } }) {
                        Text(stringResource(R.string.tsubaki_online_retry))
                    }
                }
                val original = replacing
                if (original != null) {
                    ReplacementContent(original)
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(enabled = !busy, onClick = { task { refresh() } }) {
                            Text(stringResource(R.string.tsubaki_online_shelf_reload))
                        }
                        var managementExpanded by remember { mutableStateOf(false) }
                        Box {
                            TextButton(enabled = !busy && !selecting, onClick = { managementExpanded = true }) {
                                Text(stringResource(R.string.tsubaki_ui_shelf_tools))
                            }
                            DropdownMenu(expanded = managementExpanded, onDismissRequest = { managementExpanded = false }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.rc21_shelf_appearance)) },
                                    enabled = !busy && !selecting,
                                    onClick = { managementExpanded = false; appearanceOpen = true },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.tsubaki_online_offline_library)) },
                                    enabled = !busy && !selecting,
                                    onClick = {
                                        managementExpanded = false
                                        OnlineLibraryNavigation.openOffline(parentFragmentManager)
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.tsubaki_legado_sources)) },
                                    enabled = !busy && !selecting,
                                    onClick = {
                                        managementExpanded = false
                                        val manager = parentFragmentManager
                                        if (OnlineLibraryNavigation.canOpenReader(manager)) {
                                            if (manager.fragments.any { it is LegadoSourcesDialog }) dismiss()
                                            else OnlineLibraryNavigation.openSources(manager)
                                        }
                                    },
                                )
                            }
                        }
                    }
                    val all = entries
                    val (snapshotNow, snapshotZone) = smartClock
                    val metadata = remember(all) { all.orEmpty().associateWith { it.metadata() } }
                    val smartCounts = remember(metadata, smartClock) {
                        OnlineSmartShelf.summarize(metadata.values.toList(), snapshotNow, snapshotZone)
                    }
                    val smartItems = remember(all, metadata, smartClock, smartCollection) {
                        OnlineSmartShelf.select(all.orEmpty(), smartCollection, snapshotNow, snapshotZone) {
                            metadata.getValue(it)
                        }
                    }
                    OutlinedTextField(value = query, onValueChange = {
                        query = it.take(128)
                        visibleCount = 30
                    }, label = { Text(stringResource(R.string.tsubaki_online_shelf_search)) },
                        singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
                    val allLabels = remember(all) { all.orEmpty().flatMap { it.entry.labels }.distinct().sorted() }
                    val activeFilters = (if (status != OnlineNovelShelfQuery.Status.ALL) 1 else 0) +
                        (if (sort != OnlineNovelShelfQuery.Sort.RECENT) 1 else 0) +
                        (if (groupFilter != null) 1 else 0) + (if (labelFilter != null) 1 else 0) +
                        (if (smartCollection != OnlineSmartShelf.Collection.ALL) 1 else 0) +
                        (if (cacheFilter != OnlineNovelShelfQuery.CacheFilter.ALL) 1 else 0)
                    val unfiltered = query.isBlank() && activeFilters == 0
                    if (all != null) {
                        LibrarySectionHeader(stringResource(R.string.tsubaki_smart_heading))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Choice(smartCollection, OnlineSmartShelf.Collection.entries.map { collection ->
                                collection to stringResource(R.string.tsubaki_smart_count,
                                    smartLabel(collection), smartCounts.counts.getValue(collection))
                            }) { smartCollection = it }
                            TextButton(enabled = !busy, onClick = { filtersExpanded = !filtersExpanded }) {
                                Text(stringResource(if (filtersExpanded) R.string.tsubaki_library_hide_filters
                                    else R.string.tsubaki_library_show_filters, activeFilters))
                            }
                            if (!unfiltered) {
                                TextButton(enabled = !busy, onClick = {
                                    query = ""
                                    status = OnlineNovelShelfQuery.Status.ALL
                                    sort = OnlineNovelShelfQuery.Sort.RECENT
                                    groupFilter = null
                                    smartCollection = OnlineSmartShelf.Collection.ALL
                                    labelFilter = null
                                    cacheFilter = OnlineNovelShelfQuery.CacheFilter.ALL
                                    visibleCount = 30
                                }) { Text(stringResource(R.string.tsubaki_library_reset_filters)) }
                            }
                        }
                    }
                    if (filtersExpanded && all != null) {
                        Text(stringResource(R.string.tsubaki_smart_counts_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Choice(status, listOf(
                                OnlineNovelShelfQuery.Status.ALL to stringResource(R.string.tsubaki_online_shelf_status_all),
                                OnlineNovelShelfQuery.Status.HAS_POSITION to stringResource(R.string.tsubaki_online_shelf_status_read),
                                OnlineNovelShelfQuery.Status.NO_POSITION to stringResource(R.string.tsubaki_online_shelf_status_unread),
                                OnlineNovelShelfQuery.Status.UNAVAILABLE to stringResource(R.string.tsubaki_online_shelf_status_invalid),
                            )) { status = it }
                            Choice(cacheFilter, listOf(
                                OnlineNovelShelfQuery.CacheFilter.ALL to stringResource(R.string.rc30_resume_cache_all),
                                OnlineNovelShelfQuery.CacheFilter.PRESENT to stringResource(R.string.rc30_resume_cache_present),
                                OnlineNovelShelfQuery.CacheFilter.ABSENT to stringResource(R.string.rc30_resume_cache_absent),
                                OnlineNovelShelfQuery.CacheFilter.UNKNOWN to stringResource(R.string.rc30_resume_cache_unknown),
                            )) { cacheFilter = it; visibleCount = 30 }
                            Choice(sort, listOf(
                                OnlineNovelShelfQuery.Sort.RECENT to stringResource(R.string.tsubaki_online_shelf_sort_recent),
                                OnlineNovelShelfQuery.Sort.ADDED to stringResource(R.string.tsubaki_online_shelf_sort_added),
                                OnlineNovelShelfQuery.Sort.TITLE to stringResource(R.string.tsubaki_online_shelf_sort_title),
                                OnlineNovelShelfQuery.Sort.AUTHOR to stringResource(R.string.tsubaki_online_shelf_sort_author),
                            )) { sort = it }
                            val groups = remember(all) { all.mapNotNull { it.entry.group }.distinct().sorted() }
                            val groupOptions = listOf<Pair<String?, String>>(
                                null to stringResource(R.string.tsubaki_online_shelf_group_all),
                                "" to stringResource(R.string.tsubaki_online_shelf_group_none),
                            ) + groups.map { it to it }
                            Choice(groupFilter, groupOptions) { groupFilter = it }
                            TextButton(enabled = !busy, onClick = { labelFilterVisible = true }) {
                                Text(when (val selectedLabel = labelFilter) {
                                    null -> stringResource(R.string.tsubaki_labels_all)
                                    "" -> stringResource(R.string.tsubaki_labels_none)
                                    else -> stringResource(R.string.tsubaki_labels_filter_value, selectedLabel)
                                })
                            }
                            val currentLabel = labelFilter
                            if (!currentLabel.isNullOrEmpty() && currentLabel in allLabels) {
                                TextButton(enabled = !busy && !selecting, onClick = { prepareRename(currentLabel) }) {
                                    Text(stringResource(R.string.tsubaki_labels_rename))
                                }
                            }
                        }
                    } else if (labelFilter != null) {
                        TextButton(enabled = !busy, onClick = { labelFilterVisible = true }) {
                            Text(labelFilter?.takeIf { it.isNotEmpty() }?.let {
                                stringResource(R.string.tsubaki_labels_filter_value, it)
                            } ?: stringResource(R.string.tsubaki_labels_none))
                        }
                    }
                    val recentEntries = remember(all) {
                        OnlineLibraryOverview.recentEntries(all.orEmpty().map {
                            OnlineLibraryOverview.Item(it.entry, it.sourceName != null,
                                it.record != null, it.record?.updatedAt)
                        })
                    }
                    if (unfiltered && !selecting && !filtersExpanded && recentEntries.isNotEmpty()) {
                        var expanded by remember { mutableStateOf(false) }
                        val recent = recentEntries.first()
                        Surface(shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = appearance.effectiveCardAlpha(wallpaper != null)),
                            modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(stringResource(R.string.rc25_recent_title), style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.semantics { heading() })
                                androidx.compose.material3.FilledTonalButton(
                                    enabled = !busy, onClick = { openEntry(recent) },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(stringResource(R.string.tsubaki_library_online_resume, recent.title))
                                }
                                if (recentEntries.size > 1) {
                                    TextButton(enabled = !busy, onClick = { expanded = !expanded }) {
                                        Text(stringResource(if (expanded) R.string.rc25_recent_collapse else R.string.rc25_recent_expand))
                                    }
                                    if (expanded) recentEntries.drop(1).forEach { entry ->
                                        key(entry.sourceUrl, entry.bookUrl) {
                                            val item = all.orEmpty().firstOrNull { it.entry == entry }
                                            OutlinedButton(enabled = !busy, onClick = { openEntry(entry) },
                                                modifier = Modifier.fillMaxWidth()) {
                                                Column(Modifier.fillMaxWidth()) {
                                                    Text(entry.title)
                                                    item?.chapter?.let { chapter ->
                                                        Text(stringResource(R.string.tsubaki_online_shelf_chapter, chapter.number, chapter.total),
                                                            style = MaterialTheme.typography.bodySmall)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    val items = remember(smartItems, metadata, query, status, sort, groupFilter, labelFilter, cacheFilter) {
                        OnlineNovelShelfQuery.select(smartItems, query, status, sort, groupFilter, labelFilter, cacheFilter) {
                            metadata.getValue(it)
                        }
                    }
                    if (all != null) {
                        if (cacheFilter != OnlineNovelShelfQuery.CacheFilter.ALL) {
                            Text(stringResource(R.string.rc30_resume_cache_hint), style = MaterialTheme.typography.bodySmall)
                        }
                        Text(stringResource(R.string.tsubaki_online_shelf_result_count, items.size),
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        if (all.isEmpty()) Text(stringResource(R.string.tsubaki_online_shelf_empty))
                        else if (items.isEmpty()) Text(stringResource(R.string.tsubaki_online_shelf_no_matches))
                    }
                    if (labelFilterVisible) {
                        LabelFilterDialog(allLabels, labelFilter, onSelect = {
                            labelFilter = it
                            visibleCount = 30
                            labelFilterVisible = false
                        }, onDismiss = { labelFilterVisible = false })
                    }
                    val shown = remember(items, visibleCount) { items.take(visibleCount) }
                    val shownEntries = remember(shown) { shown.mapTo(HashSet()) { it.entry } }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(enabled = !busy && (selecting || items.isNotEmpty()), onClick = {
                            if (selecting) clearSelection() else selecting = true
                        }) { Text(stringResource(if (selecting) R.string.tsubaki_online_shelf_batch_exit
                            else R.string.tsubaki_online_shelf_batch_enter)) }
                        if (selecting) {
                            TextButton(enabled = !busy && shownEntries.any { it !in selectedEntries }, onClick = {
                                selectedEntries = selectedEntries + shownEntries
                            }) { Text(stringResource(R.string.tsubaki_online_shelf_batch_visible)) }
                            TextButton(enabled = !busy && selectedEntries.isNotEmpty(), onClick = {
                                selectedEntries = emptySet()
                            }) { Text(stringResource(R.string.tsubaki_online_source_clear_selection)) }
                        }
                    }
                    if (selecting) {
                        val hidden = selectedEntries.count { it !in shownEntries }
                        Text(stringResource(R.string.tsubaki_online_shelf_batch_count, selectedEntries.size, hidden),
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Button(enabled = !busy && selectedEntries.isNotEmpty(), onClick = {
                                prepareBatch(BatchAction.GROUP)
                            }) { Text(stringResource(R.string.tsubaki_online_shelf_batch_group)) }
                            OutlinedButton(enabled = !busy && selectedEntries.isNotEmpty(), onClick = {
                                prepareLabelEdit(selectedEntries)
                            }) { Text(stringResource(R.string.tsubaki_labels_edit)) }
                            OutlinedButton(enabled = !busy && selectedEntries.isNotEmpty(), onClick = {
                                prepareBatch(BatchAction.REMOVE)
                            }) { Text(stringResource(R.string.tsubaki_online_shelf_batch_remove)) }
                        }
                    }
                    shown.forEach { item ->
                        val entry = item.entry
                        key(entry.sourceUrl, entry.bookUrl) {
                            Surface(shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = appearance.effectiveCardAlpha(wallpaper != null)),
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(dimensionResource(R.dimen.library_space_card)),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        if (!selecting) ShelfBookPlaceholder()
                                        if (selecting) Checkbox(checked = entry in selectedEntries, enabled = !busy,
                                            onCheckedChange = { checked ->
                                                selectedEntries = if (checked) selectedEntries + entry else selectedEntries - entry
                                            }, modifier = Modifier.semantics {
                                                contentDescription = entry.title
                                            })
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(entry.title, style = MaterialTheme.typography.titleMedium,
                                                modifier = Modifier.semantics { heading() })
                                            entry.author?.let { Text(it, style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                        }
                                    }
                                    if (item.sourceName == null) {
                                        Text(stringResource(R.string.tsubaki_online_shelf_unavailable),
                                            color = MaterialTheme.colorScheme.error,
                                            style = MaterialTheme.typography.bodySmall)
                                    } else {
                                        Text(item.sourceName, style = MaterialTheme.typography.bodySmall)
                                    }
                                    entry.group?.let {
                                        Text(stringResource(R.string.tsubaki_online_shelf_group_label, it),
                                            style = MaterialTheme.typography.bodySmall)
                                    }
                                    if (entry.labels.isNotEmpty()) {
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            entry.labels.forEach { label ->
                                                androidx.compose.material3.FilterChip(
                                                    selected = labelFilter == label,
                                                    enabled = !busy,
                                                    onClick = {
                                                        labelFilter = if (labelFilter == label) null else label
                                                        visibleCount = 30
                                                    },
                                                    label = { Text(label) },
                                                )
                                            }
                                        }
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
                                            ShelfChapterPosition.fraction(chapter.number, chapter.total)?.let { fraction ->
                                                // Directory position, not a claim of completed chapters.
                                                LinearProgressIndicator(
                                                    progress = { fraction },
                                                    modifier = Modifier.fillMaxWidth().clearAndSetSemantics { },
                                                )
                                            }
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
                                    if (!selecting) FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Button(enabled = !busy && item.sourceName != null, onClick = {
                                            openEntry(entry)
                                        }) { Text(stringResource(if (record != null) R.string.tsubaki_online_shelf_continue else R.string.tsubaki_online_read)) }
                                        var menu by remember { mutableStateOf(false) }
                                        Box {
                                            OutlinedButton(enabled = !busy, onClick = { menu = true }) {
                                                Text(stringResource(R.string.tsubaki_library_book_actions))
                                            }
                                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                                DropdownMenuItem(text = { Text(stringResource(R.string.rc30_saved_editions)) },
                                                    onClick = { menu = false; editionAnchor = entry })
                                                DropdownMenuItem(text = { Text(stringResource(R.string.tsubaki_online_replace_open)) },
                                                    onClick = {
                                                        menu = false
                                                        task {
                                                            replacementSources = withContext(Dispatchers.IO) {
                                                                sources.list().filter { it.enabled && it.supportedSubset }
                                                            }
                                                            replacementSelection = emptySet()
                                                            replacementQuery = entry.title.take(256)
                                                            replacementVisible = 30
                                                            replacementReport = null
                                                            replacing = item
                                                        }
                                                    })
                                                DropdownMenuItem(text = { Text(stringResource(R.string.tsubaki_online_shelf_group_edit)) },
                                                    onClick = {
                                                        menu = false
                                                        editingGroup = entry
                                                        groupDraft = entry.group.orEmpty()
                                                        groupError = false
                                                    })
                                                DropdownMenuItem(text = { Text(stringResource(R.string.tsubaki_labels_edit)) },
                                                    onClick = { menu = false; prepareLabelEdit(setOf(entry)) })
                                                DropdownMenuItem(text = { Text(stringResource(R.string.tsubaki_online_shelf_remove)) },
                                                    onClick = { menu = false; removing = entry })
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    val remaining = items.size - visibleCount
                    if (remaining > 0) TextButton(enabled = !busy, onClick = { visibleCount += 30 }) {
                        Text(stringResource(R.string.tsubaki_legado_show_more, remaining))
                    }
                }
            }
            }
        }
        if (appearanceOpen) AppearanceDialog()
        editionAnchor?.let { anchor -> SavedEditionsDialog(anchor) }
        renameRequest?.let { request ->
            LabelRenameDialog(
                from = request.from, count = request.affected.size, labels = request.labels,
                draft = renameDraft, onDraft = { renameDraft = it },
                busy = busy, failed = failed, onConfirm = ::applyRename,
                onDismiss = { if (!busy) renameRequest = null },
            )
        }
        if (labelEditSnapshot.isNotEmpty()) {
            LabelEditDialog(
                count = labelEditSnapshot.size,
                existing = labelEditSnapshot.flatMap { it.labels }.distinct().sorted(),
                draft = labelDraft,
                onDraft = { labelDraft = it },
                busy = busy,
                failed = failed,
                onAdd = { applyLabelEdit(true) },
                onRemove = { applyLabelEdit(false) },
                onDismiss = { if (!busy) labelEditSnapshot = emptySet() },
            )
        }
        batchAction?.let { action ->
            val grouping = action == BatchAction.GROUP
            AlertDialog(
                onDismissRequest = { if (!busy) { batchAction = null; batchSnapshot = emptySet() } },
                title = { Text(stringResource(if (grouping) R.string.tsubaki_online_shelf_batch_group
                    else R.string.tsubaki_online_shelf_batch_remove)) },
                text = {
                    Column {
                        Text(stringResource(R.string.tsubaki_online_shelf_batch_confirm, batchSnapshot.size))
                        if (grouping) {
                            OutlinedTextField(value = batchGroup, onValueChange = {
                                batchGroup = it.take(OnlineNovelShelfStore.MAX_GROUP)
                            }, enabled = !busy, singleLine = true,
                                label = { Text(stringResource(R.string.tsubaki_online_shelf_group_name)) })
                            Text(stringResource(R.string.tsubaki_online_shelf_batch_ungroup))
                        } else Text(stringResource(R.string.tsubaki_online_shelf_batch_keep_data))
                        if (failed) Text(stringResource(R.string.tsubaki_online_shelf_batch_error),
                            color = MaterialTheme.colorScheme.error)
                    }
                },
                confirmButton = {
                    TextButton(enabled = !busy && batchSnapshot.isNotEmpty(), onClick = {
                        val snapshot = batchSnapshot
                        val group = batchGroup
                        task {
                            val success = withContext(Dispatchers.IO) {
                                if (grouping) shelf.setGroupBatch(snapshot, group)
                                else shelf.removeBatch(snapshot)
                            }
                            if (!success) {
                                refresh()
                                batchSnapshot = emptySet()
                                failed = true
                            } else {
                                batchAction = null
                                batchSnapshot = emptySet()
                                clearSelection()
                                refresh()
                            }
                        }
                    }) { Text(stringResource(if (grouping) R.string.tsubaki_online_shelf_group_save
                        else R.string.tsubaki_online_shelf_remove)) }
                },
                dismissButton = {
                    TextButton(enabled = !busy, onClick = { batchAction = null; batchSnapshot = emptySet() }) {
                        Text(stringResource(android.R.string.cancel))
                    }
                },
            )
        }
        removing?.let { entry ->
            AlertDialog(
                onDismissRequest = { if (!busy) removing = null },
                title = { Text(stringResource(R.string.tsubaki_online_shelf_remove)) },
                text = {
                    Column {
                        Text(entry.title)
                        Text(stringResource(R.string.tsubaki_library_remove_notice))
                        if (failed) Text(stringResource(R.string.tsubaki_online_shelf_error),
                            color = MaterialTheme.colorScheme.error)
                    }
                },
                confirmButton = {
                    TextButton(enabled = !busy, onClick = {
                        task {
                            check(withContext(Dispatchers.IO) { shelf.removeIfUnchanged(entry) })
                            removing = null
                            refresh()
                        }
                    }) { Text(stringResource(R.string.tsubaki_online_shelf_remove)) }
                },
                dismissButton = {
                    TextButton(enabled = !busy, onClick = { removing = null }) {
                        Text(stringResource(android.R.string.cancel))
                    }
                },
            )
        }
        confirming?.let { candidate ->
            val original = replacing
            if (original != null) {
                AlertDialog(
                    onDismissRequest = { if (!busy) confirming = null },
                    title = { Text(stringResource(R.string.tsubaki_online_replace_confirm)) },
                    text = {
                        Column {
                            Text(candidate.book.title)
                            candidate.book.author?.let { Text(it) }
                            Text(candidate.source.name)
                            Text(stringResource(R.string.tsubaki_online_replace_keep))
                            if (original.chapter != null && original.record != null) {
                                TextButton(enabled = !busy, onClick = {
                                    replacementPreview = null
                                    task {
                                        val result = withTimeoutOrNull(60_000L) {
                                            withContext(Dispatchers.IO) {
                                                check(shelf.list().contains(original.entry))
                                                check(progress.loadRecord(original.entry.sourceUrl, original.entry.bookUrl) == original.record)
                                                val current = sources.list().singleOrNull {
                                                    it.url == candidate.source.url && it.enabled && it.supportedSubset &&
                                                        OnlineNovelShelfStore.fingerprint(it) ==
                                                        OnlineNovelShelfStore.fingerprint(candidate.source)
                                                } ?: error("Source changed")
                                                val directory = LegadoHttpReader(current, File(root, "cookies"),
                                                    allowRuleAjax = false).directory(candidate.book)
                                                OnlineNovelChapterMatch.match(original.chapter.title, original.chapter.volume,
                                                    directory.chapters)
                                            }
                                        }
                                        replacementPreview = result ?: OnlineNovelChapterMatch.Result.Unavailable
                                    }
                                }) { Text(stringResource(R.string.rc28_preview_chapter)) }
                                when (val preview = replacementPreview) {
                                    is OnlineNovelChapterMatch.Result.Unique -> {
                                        Text(stringResource(R.string.rc28_preview_match,
                                            preview.index + 1, preview.total, preview.title))
                                        Text(stringResource(R.string.rc28_preview_no_transfer),
                                            style = MaterialTheme.typography.bodySmall)
                                    }
                                    OnlineNovelChapterMatch.Result.Ambiguous ->
                                        Text(stringResource(R.string.rc28_preview_ambiguous))
                                    OnlineNovelChapterMatch.Result.NoMatch ->
                                        Text(stringResource(R.string.rc28_preview_no_match))
                                    OnlineNovelChapterMatch.Result.Unavailable ->
                                        Text(stringResource(R.string.rc28_preview_unavailable))
                                    null -> Unit
                                }
                            }
                            if (failed) Text(stringResource(R.string.tsubaki_online_shelf_error),
                                color = MaterialTheme.colorScheme.error)
                        }
                    },
                    confirmButton = {
                        TextButton(enabled = !busy, onClick = {
                            task {
                                withContext(Dispatchers.IO) {
                                    val current = sources.list().singleOrNull {
                                        it.url == candidate.source.url && it.enabled && it.supportedSubset &&
                                            OnlineNovelShelfStore.fingerprint(it) ==
                                            OnlineNovelShelfStore.fingerprint(candidate.source)
                                    } ?: error("Source changed")
                                    shelf.addAlternate(original.entry, current, candidate.book)
                                }
                                confirming = null
                                replacing = null
                                replacementReport = null
                                status = OnlineNovelShelfQuery.Status.ALL
                                query = ""
                                groupFilter = null
                                visibleCount = 30
                                refresh()
                            }
                        }) { Text(stringResource(R.string.tsubaki_online_replace_add)) }
                    },
                    dismissButton = {
                        TextButton(enabled = !busy, onClick = { confirming = null }) {
                            Text(stringResource(android.R.string.cancel))
                        }
                    },
                )
            }
        }
        editingGroup?.let { entry ->
            AlertDialog(
                onDismissRequest = { if (!busy) editingGroup = null },
                title = { Text(stringResource(R.string.tsubaki_online_shelf_group_edit)) },
                text = {
                    Column {
                        OutlinedTextField(value = groupDraft, onValueChange = {
                            groupDraft = it.take(OnlineNovelShelfStore.MAX_GROUP)
                            groupError = false
                        }, singleLine = true, enabled = !busy,
                            label = { Text(stringResource(R.string.tsubaki_online_shelf_group_name)) })
                        if (groupError) Text(stringResource(R.string.tsubaki_online_shelf_error),
                            color = MaterialTheme.colorScheme.error)
                    }
                },
                confirmButton = {
                    TextButton(enabled = !busy, onClick = {
                        task {
                            try {
                                val saved = withContext(Dispatchers.IO) {
                                    shelf.setGroup(entry.sourceUrl, entry.bookUrl, groupDraft)
                                }
                                check(saved)
                                editingGroup = null
                                refresh()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                groupError = true
                                failed = true
                            }
                        }
                    }) { Text(stringResource(R.string.tsubaki_online_shelf_group_save)) }
                },
                dismissButton = {
                    TextButton(enabled = !busy, onClick = { editingGroup = null }) {
                        Text(stringResource(android.R.string.cancel))
                    }
                },
            )
        }
    }

    @Composable
    private fun ReplacementContent(original: Item) {
        TextButton(enabled = !busy, onClick = {
            replacing = null
            replacementReport = null
        }) { Text(stringResource(R.string.tsubaki_legado_back)) }
        Text(original.entry.title, style = MaterialTheme.typography.titleMedium)
        original.entry.author?.let { Text(it) }
        original.chapter?.let { chapter ->
            Text(stringResource(R.string.tsubaki_online_shelf_chapter, chapter.number, chapter.total))
            Text(chapter.title)
        }
        if (original.record != null) {
            Text(stringResource(R.string.tsubaki_online_replace_progress))
        }
        Text(stringResource(R.string.tsubaki_online_replace_notice), style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(value = replacementQuery, onValueChange = { replacementQuery = it.take(256) },
            enabled = !busy, singleLine = true, modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.tsubaki_legado_query)) })
        Text(stringResource(R.string.tsubaki_online_batch_selected, replacementSelection.size,
            LegadoBatchSearch.MAX_SOURCES))
        replacementSources.take(replacementVisible).forEach { source ->
            val checked = source.url in replacementSelection
            Row {
                Checkbox(checked = checked, enabled = !busy &&
                    (checked || replacementSelection.size < LegadoBatchSearch.MAX_SOURCES),
                    onCheckedChange = { on ->
                        replacementSelection = if (on) replacementSelection + source.url
                            else replacementSelection - source.url
                    })
                Column(Modifier.padding(top = 10.dp)) {
                    Text(source.name)
                    Text(source.url, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (replacementSources.size > replacementVisible) {
            TextButton(enabled = !busy, onClick = {
                replacementVisible = (replacementVisible + 30).coerceAtMost(replacementSources.size)
            }) { Text(stringResource(R.string.tsubaki_legado_show_more,
                replacementSources.size - replacementVisible)) }
        }
        TextButton(enabled = !busy && replacementSelection.isNotEmpty() && replacementQuery.isNotBlank(),
            onClick = {
                val selected = replacementSelection.toSet()
                val term = replacementQuery.trim()
                task {
                    val cookies = File(root, "cookies")
                    val registered = withContext(Dispatchers.IO) {
                        sources.list().filter { it.enabled && it.supportedSubset && it.url in selected }
                    }
                    check(registered.map { it.url }.toSet() == selected)
                    replacementReport = LegadoBatchSearch.search(registered, term) { source, query ->
                        withContext(Dispatchers.IO) {
                            LegadoHttpReader(source, cookies, allowRuleAjax = false)
                                .search(query, maxResults = LegadoBatchSearch.MAX_BOOKS_PER_SOURCE)
                        }
                    }
                }
            }) { Text(stringResource(R.string.tsubaki_online_batch_run)) }
        val report = replacementReport ?: return
        Text(stringResource(R.string.tsubaki_online_batch_report, report.query, report.probes.size))
        val candidates = remember(original.entry, report) {
            OnlineNovelSourceReplacement.match(original.entry, report)
        }
        if (candidates.isEmpty()) Text(stringResource(R.string.tsubaki_online_replace_empty))
        candidates.forEach { candidate ->
            Text(candidate.book.title, style = MaterialTheme.typography.titleSmall)
            candidate.book.author?.let { Text(it) }
            Text(candidate.source.name)
            Text(stringResource(if (candidate.match == OnlineNovelSourceReplacement.Match.TITLE_AND_AUTHOR)
                R.string.tsubaki_online_replace_title_author else R.string.tsubaki_online_replace_title_only))
            TextButton(enabled = !busy, onClick = { replacementPreview = null; confirming = candidate }) {
                Text(stringResource(R.string.tsubaki_online_replace_add))
            }
        }
        for (probe in report.probes) {
            val label = when (probe.status) {
                LegadoBatchSearch.Status.RESULTS -> R.string.tsubaki_online_batch_results
                LegadoBatchSearch.Status.EMPTY -> R.string.tsubaki_online_batch_empty
                LegadoBatchSearch.Status.FAILED -> R.string.tsubaki_online_batch_failed
                LegadoBatchSearch.Status.TIMEOUT -> R.string.tsubaki_online_batch_timeout
            }
            Text(probe.source.name + " · " + stringResource(label), style = MaterialTheme.typography.bodySmall)
        }
    }
    companion object {
        private const val ARG_INITIAL_QUERY = "initial_shelf_query"

        internal fun newInstance(query: String?) = OnlineNovelShelfDialog().apply {
            arguments = Bundle().apply { putString(ARG_INITIAL_QUERY, query.orEmpty().take(128)) }
        }
    }
}

/** Local decorative book placeholder; no source request or synthetic cover metadata. */
@Composable
private fun ShelfBookPlaceholder() {
    Surface(
        modifier = Modifier.width(56.dp).height(78.dp),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_scope_novel), contentDescription = null)
        }
    }
}
