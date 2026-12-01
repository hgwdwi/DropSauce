package org.koitharu.kotatsu.legado

import android.os.Bundle
import android.graphics.Bitmap
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.lifecycle.repeatOnLifecycle
import android.view.ViewGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.Lifecycle
import androidx.compose.material3.Switch
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Slider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.pointerInput
import java.io.IOException
import org.jsoup.Jsoup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.koitharu.kotatsu.R
import org.koitharu.kotatsu.reader.ui.ReaderActionRow
import org.koitharu.kotatsu.reader.ui.ReaderPositionHeader
import org.koitharu.kotatsu.core.ui.ComposeAlertDialogFragment
import org.koitharu.kotatsu.stats.data.trackOnlineReading
import java.io.File

/** Separate full-window, illustrated online reader. Only bounded book seed arguments survive recreation. */
class OnlineNovelReaderDialog : ComposeAlertDialogFragment() {
    private val sourceUrl get() = requireArguments().getString(ARG_SOURCE).orEmpty()
    private val bookUrl get() = requireArguments().getString(ARG_BOOK).orEmpty()
    private val bookTitle get() = requireArguments().getString(ARG_TITLE).orEmpty()
    private val progress by lazy { OnlineNovelProgressStore(requireContext()) }
    private val settings by lazy {
        requireContext().applicationContext.getSharedPreferences("legado_online_reader_settings", android.content.Context.MODE_PRIVATE)
    }
    private val profileKey by lazy { BookWallpaperKey.of(sourceUrl, bookUrl) }
    private val bookProfiles by lazy {
        BookReadingProfiles(requireContext().getSharedPreferences("online_book_reading_profiles", android.content.Context.MODE_PRIVATE))
    }
    private var bookProfileActive by mutableStateOf(false)
    private var bookProfileFailed by mutableStateOf(false)
    private var preferences by mutableStateOf(OnlineNovelReaderPreferences())
    private var settingsVisible by mutableStateOf(false)
    private var quickLayoutVisible by mutableStateOf(false)
    private var breakReminderVisible by mutableStateOf(false)
    private var breakElapsedMs = 0L
    private var autoScrolling by mutableStateOf(false)
    private var readerResumed by mutableStateOf(false)
    private val wallpaperStore by lazy { OnlineReaderWallpaperStore(requireContext()) }
    private val bookWallpaperStore by lazy {
        OnlineReaderWallpaperStore(requireContext(), bookKey = BookWallpaperKey.of(sourceUrl, bookUrl))
    }
    private data class WallpaperSelection(val bitmap: Bitmap?, val bookOverride: Boolean)
    private fun loadWallpaper(): WallpaperSelection {
        val local = bookWallpaperStore.load()
        return if (local != null) WallpaperSelection(local, true)
        else WallpaperSelection(wallpaperStore.load(), false)
    }
    private var bookWallpaperActive by mutableStateOf(false)
    private var wallpaper by mutableStateOf<Bitmap?>(null)
    private var wallpaperBusy by mutableStateOf(true)
    private var wallpaperFailed by mutableStateOf(false)
    private val wallpaperPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) wallpaperTask { wallpaperStore.importImage(uri); loadWallpaper() }
    }
    private val bookWallpaperPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) wallpaperTask { WallpaperSelection(bookWallpaperStore.importImage(uri), true) }
    }

    private fun wallpaperTask(action: () -> WallpaperSelection) {
        if (wallpaperBusy || view == null) return
        wallpaperBusy = true
        wallpaperFailed = false
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val selection = withContext(Dispatchers.IO) { action() }
                wallpaper = selection.bitmap
                bookWallpaperActive = selection.bookOverride
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                wallpaperFailed = true
            } finally {
                wallpaperBusy = false
            }
        }
    }
    private val bookmarkStore by lazy {
        OnlineNovelBookmarkStore(File(requireContext().applicationContext.filesDir, "legado"))
    }
    private var bookmarkKey: String? = null
    private var bookmarksVisible by mutableStateOf(false)
    private var bookmarks by mutableStateOf<List<OnlineNovelBookmarkStore.Bookmark>>(emptyList())
    private var bookmarkBusy by mutableStateOf(false)
    private var bookmarkFailed by mutableStateOf(false)
    private var visibleBlock by mutableIntStateOf(0)
    private var directoryQuery by mutableStateOf("")
    private var directoryScope by mutableStateOf(OnlineNovelDirectoryQuery.Scope.ALL)
    private var controlsRevealed by mutableStateOf(false)
    private var tapNavigationEnabled by mutableStateOf(false)
    private var prefetchEnabled by mutableStateOf(false)
    @Volatile private var preferCachedText = false
    private var weakNetworkMode by mutableStateOf(false)
    private var cachedOnly by mutableStateOf(false)
    private var offlineDisk: OnlineNovelDiskCache? = null
    private var offlineAvailable by mutableStateOf<Set<String>>(emptySet())
    private var prefetchJob: Job? = null

    private var session: OnlineNovelSession? = null
    private var chapters by mutableStateOf<List<LegadoCssReader.Chapter>>(emptyList())
    private var page by mutableStateOf<OnlineNovelSession.Page?>(null)
    private var illustrations: OnlineNovelIllustrations? = null
    private var revision by mutableIntStateOf(0)
    private var busy by mutableStateOf(false)
    private var failed by mutableStateOf(false)
    private var missing by mutableStateOf(false)
    private var saveFailed by mutableStateOf(false)
    private var directoryVisible by mutableStateOf(false)
    private var retry: (suspend () -> Unit)? = null
    private var latest: OnlineNovelSession.Position? = null
    private var savedCheckpoint: OnlineNovelSession.Position? = null
    private var checkpointJob: Job? = null
    private val saveLock = Mutex()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val localProfile = bookProfiles.load(profileKey)
        bookProfileActive = localProfile != null
        preferences = localProfile ?: OnlineNovelReaderPreferences.load(settings)
        prefetchEnabled = settings.getBoolean("prefetch_next", false)
        weakNetworkMode = runCatching { settings.getBoolean("rc29_weak_network", false) }.getOrDefault(false)
        preferCachedText = weakNetworkMode
        tapNavigationEnabled = runCatching { settings.getBoolean("rc29_tap_navigation", false) }.getOrDefault(false)
        directoryQuery = savedInstanceState?.getString("directory_query").orEmpty().take(100)
        controlsRevealed = savedInstanceState?.getBoolean("controls_revealed") ?: false
        cachedOnly = savedInstanceState?.getBoolean(STATE_CACHED_ONLY, requireArguments().getBoolean(ARG_CACHED_ONLY))
            ?: requireArguments().getBoolean(ARG_CACHED_ONLY)
        savedInstanceState?.getString(STATE_CHAPTER)?.let { url ->
            latest = OnlineNovelSession.Position(url, savedInstanceState.getInt(STATE_OFFSET).coerceAtLeast(0),
                savedInstanceState.getInt(STATE_BLOCK, -1).takeIf { it >= 0 })
        }
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        latest?.let {
            outState.putString(STATE_CHAPTER, it.chapterUrl)
            outState.putInt(STATE_OFFSET, it.characterOffset)
            outState.putInt(STATE_BLOCK, it.blockIndex ?: -1)
        }
        outState.putBoolean(STATE_CACHED_ONLY, cachedOnly)
        outState.putString("directory_query", directoryQuery)
        outState.putBoolean("controls_revealed", controlsRevealed)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        readerResumed = true
        schedulePrefetch()
    }

    override fun onPause() {
        readerResumed = false
        autoScrolling = false
        prefetchJob?.cancel()
        prefetchJob = null
        // Best effort for system back/background. Explicit close also flushes before dismissal.
        if (view != null && !busy && latest != savedCheckpoint) {
            viewLifecycleOwner.lifecycleScope.launch { flushCheckpoint() }
        }
        super.onPause()
    }

    private fun task(action: suspend () -> Unit) {
        if (busy || view == null) return
        autoScrolling = false
        busy = true
        failed = false
        retry = action
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Do not expose URLs, rule values or headers in error messages.
                failed = true
                if (cachedOnly) {
                    val disk = offlineDisk
                    if (disk != null) {
                        offlineAvailable = withContext(Dispatchers.IO) {
                            disk.cachedChapterUrls(bookUrl, chapters)
                        }
                    }
                }
            } finally {
                busy = false
            }
        }
    }

    private suspend fun initialize() {
        val root = File(requireContext().applicationContext.filesDir, "legado")
        val source = withContext(Dispatchers.IO) {
            LegadoSourceStore(root).list().singleOrNull {
                it.url == sourceUrl && it.enabled && it.supportedSubset
            }
        } ?: error("Source unavailable")
        requireArguments().getString(ARG_SOURCE_FINGERPRINT)?.let { expected ->
            require(OnlineNovelShelfStore.fingerprint(source) == expected) { "Source changed" }
        }
        val seedVars = requireArguments().getBundle(ARG_VARIABLES)
        val vars = seedVars?.let { bundle -> bundle.keySet().associateWith { bundle.getString(it).orEmpty() } }.orEmpty()
        // Transient search variables may identify a different book at the same URL.
        // Do not persist bookmarks for such seeds.
        bookmarkKey = if (vars.isEmpty()) OnlineNovelBookmarkStore.key(
            sourceUrl, bookUrl, OnlineNovelShelfStore.fingerprint(source),
        ) else null
        val reader = LegadoHttpReader(source, File(root, "cookies"))
        val disk = OnlineNovelDiskCache(File(requireContext().applicationContext.cacheDir, "legado-online-v1"),
            source.url, source.original.toString())
        val directory = if (cachedOnly) {
            withContext(Dispatchers.IO) { disk.readDirectory(bookUrl) }?.chapters
                ?: throw IOException("Cached directory unavailable")
        } else {
            try {
                val fetched = reader.directory(LegadoCssReader.Book(bookTitle, bookUrl, variables = vars))
                require(fetched.chapters.isNotEmpty())
                withContext(Dispatchers.IO) {
                    runCatching { disk.writeDirectory(bookUrl, fetched.book.title, fetched.chapters) }
                }
                fetched.chapters
            } catch (e: IOException) {
                val cached = withContext(Dispatchers.IO) { disk.readDirectory(bookUrl) } ?: throw e
                cachedOnly = true
                cached.chapters
            }
        }
        require(directory.isNotEmpty())
        val offline = cachedOnly
        offlineDisk = if (offline) disk else null
        offlineAvailable = if (offline) withContext(Dispatchers.IO) {
            disk.cachedChapterUrls(bookUrl, directory)
        } else emptySet()
        illustrations = OnlineNovelIllustrations(reader, disk, bookUrl, source.url, offline)
        val nextSession = OnlineNovelSession(directory, { error("Mixed loader required") }, loadMixed = { chapter ->
            val rich = withContext(Dispatchers.IO) {
                runCatching { disk.readRich(bookUrl, chapter.url) }.getOrNull()
            }
            val parsed = rich?.let { html ->
                withContext(Dispatchers.Default) {
                    runCatching { OnlineNovelMixedContent.parse(html, chapter.url, source.url) }.getOrNull()
                }
            }
            if (parsed != null) parsed else {
                val legacy = withContext(Dispatchers.IO) {
                    runCatching { disk.readChapter(bookUrl, chapter.url) }.getOrNull()
                }
                val cachedText = OnlineNovelCacheReadPolicy.preferredPlain(legacy, offline, preferCachedText)
                if (cachedText != null) {
                    OnlineNovelMixedContent.plain(cachedText, fallback = true)
                } else if (offline) {
                    throw IOException("Chapter not cached")
                } else {
                    val html = try {
                        reader.content(chapter, preserveIllustrations = true)
                    } catch (e: IllegalArgumentException) {
                        if (e.message != "Illustrated chapters with replaceRegex are unsupported") throw e
                        null
                    } catch (e: IOException) {
                        if (legacy == null) throw e
                        null
                    }
                    if (html != null) {
                        val content = withContext(Dispatchers.Default) {
                            OnlineNovelMixedContent.parse(html, chapter.url, source.url)
                        }
                        withContext(Dispatchers.IO) {
                            runCatching { disk.writeRich(bookUrl, chapter.url, html) }
                        }
                        content
                    } else {
                        val text = legacy ?: withContext(Dispatchers.Default) {
                            LegadoTextExtractor.extract(Jsoup.parseBodyFragment(reader.content(chapter)).body())
                        }
                        require(text.isNotBlank() && text.length <= 2_000_000)
                        withContext(Dispatchers.IO) {
                            runCatching { disk.writeChapter(bookUrl, chapter.url, text) }
                        }
                        OnlineNovelMixedContent.plain(text, fallback = true)
                    }
                }
            }
        })
        chapters = directory
        session = nextSession
        val position = latest ?: progress.load(sourceUrl, bookUrl)
        if (position == null) {
            if (offline && directory.first().url !in offlineAvailable) directoryVisible = true
            else display(nextSession.open())
        } else {
            latest = position
            if (offline && position.chapterUrl !in offlineAvailable) {
                directoryVisible = true
                return
            }
            val restored = nextSession.restore(position)
            if (restored == null) {
                missing = true
                directoryVisible = true
            } else display(restored)
        }
    }

    private suspend fun display(next: OnlineNovelSession.Page) {
        latest = next.position
        page = next
        visibleBlock = restoredBlock(next.blocks, next.position)
        revision++
        missing = false
        directoryVisible = false
        flushCheckpoint()
        schedulePrefetch()
    }

    private fun schedulePrefetch() {
        prefetchJob?.cancel()
        val active = session ?: return
        if (!OnlineNovelCacheReadPolicy.allowPrefetch(prefetchEnabled, cachedOnly, weakNetworkMode) || page?.hasNext != true || view == null ||
            !viewLifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        prefetchJob = viewLifecycleOwner.lifecycleScope.launch {
            delay(750)
            try {
                active.prefetchNext()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Speculative loads must not replace the visible page or show a foreground error.
            }
        }
    }

    private fun jump(index: Int) = task {
        prefetchJob?.cancelAndJoin()
        prefetchJob = null
        flushCheckpoint()
        display(requireNotNull(session).open(index))
    }

    private fun bookmarkTask(action: suspend () -> Unit) {
        if (bookmarkBusy || busy || view == null) return
        bookmarkBusy = true
        bookmarkFailed = false
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                bookmarkFailed = true
            } finally {
                bookmarkBusy = false
            }
        }
    }

    private suspend fun reloadBookmarks() {
        val key = requireNotNull(bookmarkKey)
        bookmarks = withContext(Dispatchers.IO) { bookmarkStore.list(key) }
    }

    private fun openBookmarks() {
        if (bookmarkKey == null || busy) return
        bookmarksVisible = true
        bookmarks = emptyList()
        bookmarkTask { reloadBookmarks() }
    }

    private fun jumpBookmark(item: OnlineNovelBookmarkStore.Bookmark) {
        if (bookmarkBusy || busy || item.bookKey != bookmarkKey ||
            chapters.none { it.url == item.chapterUrl } ||
            (cachedOnly && item.chapterUrl !in offlineAvailable)) return
        bookmarksVisible = false
        task {
            prefetchJob?.cancelAndJoin()
            prefetchJob = null
            flushCheckpoint()
            val restored = requireNotNull(session).restore(item.position())
                ?: error("Bookmark chapter missing")
            display(restored)
        }
    }

    private fun checkpoint(url: String, offset: Int, index: Int) {
        if (busy || settingsVisible || quickLayoutVisible || page?.position?.chapterUrl != url || directoryVisible) return
        visibleBlock = index
        val position = OnlineNovelSession.Position(url, offset, index)
        if (position == latest) return
        latest = position
        checkpointJob?.cancel()
        checkpointJob = viewLifecycleOwner.lifecycleScope.launch {
            delay(500)
            saveCheckpoint(position)
        }
    }

    private suspend fun flushCheckpoint() {
        checkpointJob?.cancelAndJoin()
        checkpointJob = null
        latest?.let { saveCheckpoint(it) }
    }

    private suspend fun saveCheckpoint(position: OnlineNovelSession.Position) = saveLock.withLock {
        if (position != latest || position == savedCheckpoint) return@withLock
        try {
            saveFailed = !progress.save(sourceUrl, bookUrl, position)
            if (!saveFailed) savedCheckpoint = position
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            saveFailed = true
        }
    }

    private fun restoredBlock(blocks: List<OnlineNovelMixedContent.Block>, anchor: OnlineNovelSession.Position): Int =
        OnlineNovelChapterLocation.restore(blocks, anchor)

    private fun setEffectivePreferences(value: OnlineNovelReaderPreferences) {
        if (preferences.breakMinutes != value.breakMinutes) {
            breakElapsedMs = 0L
            breakReminderVisible = false
        }
        preferences = value
    }

    private fun updatePreferences(value: OnlineNovelReaderPreferences) {
        val normalized = value.normalized()
        if (bookProfileActive) {
            if (!bookProfiles.save(profileKey, normalized)) {
                bookProfileFailed = true
                return
            }
        } else normalized.save(settings)
        bookProfileFailed = false
        setEffectivePreferences(normalized)
    }

    private fun changeBookProfile(enabled: Boolean) {
        bookProfileFailed = false
        if (enabled == bookProfileActive) return
        if (enabled) {
            if (!bookProfiles.save(profileKey, preferences)) {
                bookProfileFailed = true
                return
            }
            bookProfileActive = true
        } else {
            bookProfiles.clear(profileKey)
            bookProfileActive = false
            setEffectivePreferences(OnlineNovelReaderPreferences.load(settings))
        }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    override fun Content() {
        var viewedIllustration by remember { mutableStateOf<Bitmap?>(null) }
        LaunchedEffect(page?.position?.chapterUrl) { viewedIllustration = null }
        LaunchedEffect(Unit) {
            wallpaperBusy = true
            wallpaperFailed = false
            try {
                val selection = withContext(Dispatchers.IO) { loadWallpaper() }
                wallpaper = selection.bitmap
                bookWallpaperActive = selection.bookOverride
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                wallpaperFailed = true
            } finally {
                wallpaperBusy = false
            }
        }
        LaunchedEffect(Unit) {
            if (session == null && !busy) task { initialize() }
        }
        LaunchedEffect(Unit) {
            val context = requireContext().applicationContext
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                trackOnlineReading(context, snapshotFlow {
                    page != null && !busy && !failed && !missing &&
                        !directoryVisible && !settingsVisible && !quickLayoutVisible && !breakReminderVisible && !bookmarksVisible && !bookmarkBusy && viewedIllustration == null
                })
            }
        }
        var themeHour by remember { mutableIntStateOf(java.time.LocalTime.now().hour) }
        LaunchedEffect(preferences.automaticTheme, readerResumed) {
            if (preferences.automaticTheme && readerResumed) {
                while (true) {
                    themeHour = java.time.LocalTime.now().hour
                    delay(30_000L)
                }
            }
        }
        val appScheme = MaterialTheme.colorScheme
        val scheme = readerColorScheme(preferences.effectiveTheme(themeHour), appScheme)
        MaterialTheme(colorScheme = scheme) {
        Surface(modifier = Modifier.fillMaxSize(), color = scheme.background, contentColor = scheme.onBackground) {
            BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            val compactHeight = OnlineReaderViewport.compact(maxHeight.value)
            Column(Modifier.fillMaxSize().padding(horizontal = preferences.margin.dp)) {
                val controlsVisible = OnlineImmersiveControls.visible(
                    preferences.immersive, controlsRevealed, page == null || directoryVisible || busy || failed || missing,
                )
                if (!controlsVisible) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        if (autoScrolling) {
                            TextButton(onClick = { autoScrolling = false }) {
                                Text(stringResource(R.string.rc23_auto_pause))
                            }
                        }
                        TextButton(onClick = {
                            autoScrolling = false
                            controlsRevealed = true
                        }) {
                            Text(stringResource(R.string.tsubaki_online_show_controls))
                        }
                    }
                } else if (!compactHeight || page == null || directoryVisible) {
                    ReaderPositionHeader(bookTitle, maxTitleLines = if (compactHeight) 1 else 2)
                }
                if (controlsVisible) ReaderActionRow(compact = compactHeight) {
                    TextButton(onClick = {
                        if (busy) dismiss() else task { flushCheckpoint(); dismiss() }
                    }) { Text(stringResource(R.string.tsubaki_legado_back)) }
                    androidx.compose.material3.FilledTonalButton(enabled = !busy && chapters.isNotEmpty(), onClick = {
                        if (page != null || !directoryVisible) { autoScrolling = false; directoryVisible = !directoryVisible; directoryQuery = "" }
                    }) { OnlineReaderToolLabel(R.drawable.ic_list, R.string.tsubaki_online_directory) }
                    TextButton(onClick = { autoScrolling = false; settingsVisible = true }) {
                        OnlineReaderToolLabel(R.drawable.ic_tune, R.string.tsubaki_online_settings)
                    }
                    TextButton(enabled = !busy && !bookmarkBusy && bookmarkKey != null && chapters.isNotEmpty(),
                        onClick = { autoScrolling = false; openBookmarks() }) {
                        OnlineReaderToolLabel(R.drawable.ic_bookmark, R.string.tsubaki_online_bookmarks)
                    }
                    if (page != null && !directoryVisible && !busy && !failed) {
                        TextButton(onClick = {
                            if (!preferences.immersive) updatePreferences(preferences.copy(immersive = true))
                            controlsRevealed = false
                        }) { Text(stringResource(R.string.tsubaki_online_hide_controls)) }
                    }
                    run {
                        var menu by remember { mutableStateOf(false) }
                        Box {
                            TextButton(enabled = !busy, onClick = { menu = true }) {
                                Text(stringResource(R.string.tsubaki_online_reader_more))
                            }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = {
                                    Text(stringResource(R.string.rc29_tap_navigation))
                                }, trailingIcon = {
                                    Switch(checked = tapNavigationEnabled, onCheckedChange = null)
                                }, onClick = {
                                    menu = false
                                    autoScrolling = false
                                    tapNavigationEnabled = !tapNavigationEnabled
                                    settings.edit().putBoolean("rc29_tap_navigation", tapNavigationEnabled).apply()
                                })
                                DropdownMenuItem(text = {
                                    Text(stringResource(R.string.rc25_quick_layout))
                                }, enabled = page != null && !directoryVisible && !busy && !failed && !missing,
                                    onClick = { menu = false; autoScrolling = false; quickLayoutVisible = true })
                                if (!cachedOnly) DropdownMenuItem(text = {
                                    Text(stringResource(R.string.rc29_weak_network_mode))
                                }, trailingIcon = {
                                    Switch(checked = weakNetworkMode, onCheckedChange = null)
                                }, onClick = {
                                    menu = false
                                    weakNetworkMode = !weakNetworkMode
                                    preferCachedText = weakNetworkMode
                                    settings.edit().putBoolean("rc29_weak_network", weakNetworkMode).apply()
                                    if (weakNetworkMode) {
                                        prefetchJob?.cancel()
                                        prefetchJob = null
                                    } else schedulePrefetch()
                                })
                                if (!cachedOnly) DropdownMenuItem(text = {
                                    Text(stringResource(R.string.tsubaki_online_prefetch))
                                }, trailingIcon = {
                                    Switch(checked = prefetchEnabled, onCheckedChange = null)
                                }, onClick = {
                                    menu = false
                                    prefetchEnabled = !prefetchEnabled
                                    settings.edit().putBoolean("prefetch_next", prefetchEnabled).apply()
                                    if (prefetchEnabled) schedulePrefetch() else {
                                        prefetchJob?.cancel()
                                        prefetchJob = null
                                    }
                                })
                            }
                        }
                    }
                }
                if (controlsVisible && weakNetworkMode && !cachedOnly)
                    Text(stringResource(R.string.rc29_weak_network_notice), style = MaterialTheme.typography.labelSmall)
                if (controlsVisible && cachedOnly) Text(stringResource(R.string.tsubaki_online_cached_only),
                    style = MaterialTheme.typography.labelMedium)
                if (busy) Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.padding(8.dp))
                    Text(stringResource(R.string.tsubaki_legado_loading))
                }
                if (failed) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.tsubaki_online_load_failed), Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.error)
                    TextButton(enabled = !busy, onClick = { retry?.let { task(it) } }) {
                        Text(stringResource(R.string.tsubaki_online_retry))
                    }
                }
                if (saveFailed) Text(stringResource(R.string.tsubaki_online_save_failed),
                    color = MaterialTheme.colorScheme.error)
                if (missing) Text(stringResource(R.string.tsubaki_online_missing_chapter))
                val current = page
                if (directoryVisible) {
                    OutlinedTextField(value = directoryQuery, onValueChange = { directoryQuery = it.take(100) },
                        label = { Text(stringResource(R.string.tsubaki_online_find_chapter)) },
                        singleLine = true, modifier = Modifier.fillMaxWidth())
                    val scope = if (cachedOnly) directoryScope else OnlineNovelDirectoryQuery.Scope.ALL
                    val matches = remember(chapters, directoryQuery, scope, offlineAvailable) {
                        OnlineNovelDirectoryQuery.select(chapters, directoryQuery, scope, offlineAvailable)
                    }
                    val volumes = remember(chapters) { OnlineNovelVolumeDirectory.groups(chapters) }
                    var collapsed by remember(chapters) { mutableStateOf(emptySet<Int>()) }
                    val searching = directoryQuery.isNotBlank()
                    val rows = remember(volumes, matches, collapsed, searching) {
                        OnlineNovelVolumeDirectory.rows(volumes, matches, collapsed, searching)
                    }
                    val list = rememberLazyListState(initialFirstVisibleItemIndex =
                        OnlineNovelVolumeDirectory.initialIndex(rows, current?.index))
                    // Toggling a group must not scroll back to the current chapter.
                    LaunchedEffect(matches, directoryQuery, current?.index) {
                        if (rows.isNotEmpty()) list.scrollToItem(
                            if (searching) 0 else OnlineNovelVolumeDirectory.initialIndex(rows, current?.index))
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (!searching && volumes.any { it.title != null }) {
                            TextButton(enabled = !busy && collapsed.isNotEmpty(), onClick = {
                                collapsed = emptySet()
                            }) { Text(stringResource(R.string.rc29_expand_volumes)) }
                            TextButton(enabled = !busy, onClick = {
                                collapsed = volumes.filter { it.title != null }.mapTo(HashSet()) { it.start }
                            }) { Text(stringResource(R.string.rc29_collapse_volumes)) }
                        }
                        if (cachedOnly) TextButton(enabled = !busy, onClick = {
                            directoryScope = if (directoryScope == OnlineNovelDirectoryQuery.Scope.ALL)
                                OnlineNovelDirectoryQuery.Scope.CACHED else OnlineNovelDirectoryQuery.Scope.ALL
                        }) { Text(stringResource(if (scope == OnlineNovelDirectoryQuery.Scope.CACHED)
                            R.string.tsubaki_online_directory_cached else R.string.tsubaki_online_directory_all)) }
                        if (current != null) TextButton(enabled = !busy, onClick = {
                            directoryQuery = ""
                            directoryScope = OnlineNovelDirectoryQuery.Scope.ALL
                            directoryVisible = false
                        }) { Text(stringResource(R.string.tsubaki_online_directory_return)) }
                    }
                    Text(stringResource(R.string.tsubaki_online_directory_count, matches.size, chapters.size),
                        style = MaterialTheme.typography.labelMedium)
                    if (matches.isEmpty()) Text(stringResource(R.string.tsubaki_online_no_chapter))
                    LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list) {
                        itemsIndexed(rows, key = { _, row -> row.key }) { _, row ->
                            if (row is OnlineNovelVolumeDirectory.Row.Header) {
                                TextButton(
                                    enabled = !busy && !searching,
                                    onClick = {
                                        collapsed = if (row.start in collapsed) collapsed - row.start else collapsed + row.start
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(Modifier.fillMaxWidth()) {
                                        Text(row.title, style = MaterialTheme.typography.titleSmall,
                                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        Text(stringResource(if (row.expanded) R.string.rc29_volume_expanded
                                            else R.string.rc29_volume_collapsed, row.count),
                                            style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                                return@itemsIndexed
                            }
                            val index = (row as OnlineNovelVolumeDirectory.Row.Chapter).index
                            val chapter = chapters[index]
                            val activeChapter = current?.index == index
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = if (activeChapter) scheme.primaryContainer else scheme.surface,
                                contentColor = if (activeChapter) scheme.onPrimaryContainer else scheme.onSurface,
                            ) {
                            TextButton(enabled = !busy && (!cachedOnly || chapter.url in offlineAvailable), onClick = { jump(index) }, modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.fillMaxWidth().semantics { selected = activeChapter }) {
                                    Text("${index + 1}. ${chapter.title}", modifier = Modifier.fillMaxWidth(),
                                        color = if (activeChapter) scheme.onPrimaryContainer
                                        else scheme.onSurface)
                                    if (current?.index == index) Text(stringResource(R.string.tsubaki_online_directory_current),
                                        style = MaterialTheme.typography.labelSmall)
                                    if (cachedOnly && chapter.url !in offlineAvailable)
                                        Text(stringResource(R.string.tsubaki_online_directory_not_cached),
                                            style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            }
                        }
                    }
                } else if (current != null) {
                    if (controlsVisible) {
                        val fraction = OnlineNovelChapterLocation.fraction(visibleBlock, current.blocks.size)
                        if (compactHeight) {
                            Text(
                                stringResource(R.string.tsubaki_online_chapter_index, current.index + 1, current.count) +
                                    " · " + stringResource(R.string.tsubaki_online_block_progress, (fraction * 100).toInt()) +
                                    " · " + current.title,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelMedium,
                            )
                        } else {
                            ReaderPositionHeader(current.title,
                                stringResource(R.string.tsubaki_online_chapter_index, current.index + 1, current.count))
                            LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                            Text(stringResource(R.string.tsubaki_online_block_progress, (fraction * 100).toInt()),
                                style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    if (current.textOnlyFallback) Text(stringResource(R.string.tsubaki_online_text_fallback),
                        style = MaterialTheme.typography.labelMedium)
                    key(revision) {
                        val displayed = current.blocks
                        val initial = remember {
                            val anchor = latest?.takeIf { it.chapterUrl == current.position.chapterUrl }
                                ?: current.position
                            restoredBlock(displayed, anchor)
                        }
                        val list = rememberLazyListState(initialFirstVisibleItemIndex = initial)
                        val scope = rememberCoroutineScope()
                        var locate by remember { mutableStateOf(false) }
                        var target by remember { mutableIntStateOf(initial) }
                        var seeking by remember { mutableStateOf(false) }
                        val density = LocalDensity.current.density
                        val scrollBlocked = busy || failed || missing || settingsVisible || quickLayoutVisible || breakReminderVisible || bookmarksVisible ||
                            bookmarkBusy || directoryVisible || locate || seeking || viewedIllustration != null
                        LaunchedEffect(scrollBlocked, readerResumed, preferences.breakMinutes) {
                            val minutes = preferences.breakMinutes
                            if (minutes > 0 && readerResumed && !scrollBlocked) {
                                var previous = android.os.SystemClock.elapsedRealtime()
                                while (readerResumed && !breakReminderVisible && preferences.breakMinutes == minutes) {
                                    delay(1_000L)
                                    if (!readerResumed) break
                                    val now = android.os.SystemClock.elapsedRealtime()
                                    breakElapsedMs = ReadingBreakTimer.advance(breakElapsedMs, now - previous, minutes)
                                    previous = now
                                    if (ReadingBreakTimer.due(breakElapsedMs, minutes)) {
                                        breakElapsedMs = 0L
                                        autoScrolling = false
                                        breakReminderVisible = true
                                        break
                                    }
                                }
                            }
                        }
                        LaunchedEffect(scrollBlocked, readerResumed) {
                            if (scrollBlocked || !readerResumed) autoScrolling = false
                        }
                        LaunchedEffect(autoScrolling, scrollBlocked, readerResumed, preferences.autoScrollSpeed, density, list) {
                            if (!autoScrolling || scrollBlocked || !readerResumed) return@LaunchedEffect
                            var previous = withFrameNanos { it }
                            while (autoScrolling && OnlineAutoScroll.eligible(readerResumed,
                                    scrollBlocked, list.canScrollForward)) {
                                val now = withFrameNanos { it }
                                val distance = OnlineAutoScroll.frameDistance(preferences.autoScrollSpeed, now - previous, density)
                                previous = now
                                if (distance > 0f) list.scrollBy(distance)
                            }
                            autoScrolling = false
                        }
                        // In immersive mode the compact top row retains a pause action.
                        if (controlsVisible) ReaderActionRow(compact = compactHeight) {
                            FilledTonalButton(enabled = autoScrolling || OnlineAutoScroll.eligible(readerResumed, scrollBlocked, list.canScrollForward),
                                onClick = {
                                    val starting = !autoScrolling
                                    if (!starting || OnlineAutoScroll.eligible(readerResumed, scrollBlocked, list.canScrollForward)) {
                                        autoScrolling = starting
                                        if (OnlineImmersiveControls.collapseOnStart(preferences.immersive, starting)) {
                                            controlsRevealed = false
                                        }
                                    }
                                }) {
                                OnlineReaderToolLabel(
                                    if (autoScrolling) R.drawable.ic_pause else R.drawable.ic_play,
                                    if (autoScrolling) R.string.rc23_auto_pause else R.string.rc23_auto_start,
                                )
                            }
                            TextButton(enabled = !busy && !failed && !missing && !seeking, onClick = {
                                autoScrolling = false
                                quickLayoutVisible = true
                            }) { Text(stringResource(R.string.rc25_quick_layout)) }
                            if (displayed.size > 1) {
                                TextButton(enabled = !busy && !seeking, onClick = {
                                    target = list.firstVisibleItemIndex.coerceIn(0, displayed.lastIndex)
                                    autoScrolling = false
                                    locate = true
                                }) { Text(stringResource(R.string.tsubaki_online_locate)) }
                            }
                        }
                        // Recheck after busy transitions as well as scrolling. Persist only an actual visible block.
                        LaunchedEffect(list, current.position.chapterUrl) {
                            snapshotFlow { Triple(list.firstVisibleItemIndex, busy || settingsVisible || quickLayoutVisible || viewedIllustration != null, seeking) }.collect { (index, loading, moving) ->
                                if (!loading && !moving) OnlineNovelChapterLocation.anchor(
                                    current.position.chapterUrl, displayed, index,
                                )?.let { checkpoint(it.chapterUrl, it.characterOffset, index) }
                            }
                        }
                        if (locate && !busy) {
                            AlertDialog(
                                onDismissRequest = { locate = false },
                                title = { Text(stringResource(R.string.tsubaki_online_locate)) },
                                text = {
                                    Column {
                                        Text(stringResource(R.string.tsubaki_online_locate_hint))
                                        Text(stringResource(R.string.tsubaki_online_locate_block, target + 1, displayed.size))
                                        Slider(value = OnlineNovelChapterLocation.fraction(target, displayed.size),
                                            onValueChange = { target = OnlineNovelChapterLocation.index(it, displayed.size) })
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            TextButton(onClick = { target = 0 }) {
                                                Text(stringResource(R.string.tsubaki_online_locate_start))
                                            }
                                            TextButton(onClick = { target = displayed.lastIndex }) {
                                                Text(stringResource(R.string.tsubaki_online_locate_end))
                                            }
                                        }
                                    }
                                },
                                confirmButton = {
                                    TextButton(enabled = !seeking, onClick = {
                                        locate = false
                                        seeking = true
                                        val destination = target
                                        scope.launch {
                                            try {
                                                list.scrollToItem(destination)
                                                // A short tail may clamp the first visible block. Save what is actually shown.
                                            } finally {
                                                seeking = false
                                            }
                                        }
                                    }) { Text(stringResource(R.string.tsubaki_online_locate_apply)) }
                                },
                                dismissButton = {
                                    TextButton(onClick = { locate = false }) {
                                        Text(stringResource(android.R.string.cancel))
                                    }
                                },
                            )
                        }
                        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                        OnlineReaderWallpaper(wallpaper, preferences.wallpaperPercent, Modifier.matchParentSize())
                        PaperTextureLayer(preferences.paperTexture, scheme.background, Modifier.matchParentSize())
                        LazyColumn(Modifier.align(Alignment.TopCenter)
                            .readingColumnWidth(preferences.columnWidth)
                            .fillMaxSize().pointerInput(list) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                autoScrolling = false
                            }
                        }, state = list,
                            verticalArrangement = Arrangement.spacedBy(preferences.spacing.dp)) {
                            itemsIndexed(displayed, key = { index, _ -> index }) { index, block ->
                                when (block) {
                                    is OnlineNovelMixedContent.Block.Text ->
                                        Text(visuallyIndented(block.text, preferences.paragraphIndent, ReadingParagraphs.startsParagraph(displayed, index)),
                                            fontSize = preferences.fontSize.sp,
                                            lineHeight = (preferences.fontSize * preferences.linePercent / 100f).sp,
                                            fontFamily = readerFont(preferences.font),
                                            letterSpacing = (preferences.letterSpacingTenths / 10f).sp,
                                            textAlign = if (preferences.justify) TextAlign.Justify else TextAlign.Start,
                                            modifier = Modifier.fillMaxWidth().then(
                                                if (tapNavigationEnabled && !scrollBlocked) Modifier.pointerInput(list, preferences.immersive, controlsRevealed) {
                                                    detectTapGestures { point ->
                                                        autoScrolling = false
                                                        when (OnlineNovelTapNavigation.action(point.x, size.width)) {
                                                            OnlineNovelTapNavigation.Action.BACK,
                                                            OnlineNovelTapNavigation.Action.FORWARD -> {
                                                                val action = OnlineNovelTapNavigation.action(point.x, size.width)
                                                                val height = list.layoutInfo.viewportEndOffset - list.layoutInfo.viewportStartOffset
                                                                val distance = OnlineNovelTapNavigation.distance(action, height)
                                                                if (distance != 0f) scope.launch { list.animateScrollBy(distance) }
                                                            }
                                                            OnlineNovelTapNavigation.Action.CENTER -> {
                                                                if (preferences.immersive) controlsRevealed = !controlsRevealed
                                                                else quickLayoutVisible = true
                                                            }
                                                            OnlineNovelTapNavigation.Action.NONE -> Unit
                                                        }
                                                    }
                                                } else Modifier))
                                    is OnlineNovelMixedContent.Block.Image ->
                                        illustrations?.let { loader -> IllustrationBlock(loader, block.url) { image ->
                                            autoScrolling = false
                                            viewedIllustration = image
                                        } }
                                }
                            }
                        }
                        }
                    }
                    if (controlsVisible) OnlineChapterDock(
                        compact = compactHeight,
                        previousEnabled = !busy && current.hasPrevious && (!cachedOnly || chapters.getOrNull(current.index - 1)?.url in offlineAvailable),
                        nextEnabled = !busy && current.hasNext && (!cachedOnly || chapters.getOrNull(current.index + 1)?.url in offlineAvailable),
                        onPrevious = { jump(current.index - 1) },
                        onNext = { jump(current.index + 1) },
                    )
                } else {
                    Box(Modifier.weight(1f).fillMaxWidth())
                }
            }
            }
        }
        if (settingsVisible) OnlineNovelSettingsDialog(preferences, ::updatePreferences, appScheme, themeHour,
            wallpaper = wallpaper, wallpaperBusy = wallpaperBusy, wallpaperFailed = wallpaperFailed,
            onChooseWallpaper = { wallpaperPicker.launch("image/*") },
            onClearWallpaper = { wallpaperTask { wallpaperStore.clear(); loadWallpaper() } },
            bookWallpaperActive = bookWallpaperActive,
            onChooseBookWallpaper = { bookWallpaperPicker.launch("image/*") },
            onClearBookWallpaper = { wallpaperTask { bookWallpaperStore.clear(); loadWallpaper() } },
            bookProfileActive = bookProfileActive, bookProfileFailed = bookProfileFailed,
            onBookProfileChange = ::changeBookProfile,
            onDismiss = { settingsVisible = false })
        if (quickLayoutVisible) OnlineQuickLayoutDialog(preferences, ::updatePreferences,
            wallpaperAvailable = wallpaper != null, bookProfileActive = bookProfileActive,
            onDismiss = { quickLayoutVisible = false },
            onFullSettings = { quickLayoutVisible = false; settingsVisible = true })
        if (breakReminderVisible) AlertDialog(
            onDismissRequest = { breakReminderVisible = false },
            title = { Text(stringResource(R.string.rc25_break_reminder)) },
            text = { Text(stringResource(R.string.rc25_break_message, preferences.breakMinutes)) },
            confirmButton = { TextButton(onClick = { breakReminderVisible = false }) {
                Text(stringResource(R.string.rc25_break_continue))
            } },
            dismissButton = { TextButton(onClick = {
                breakReminderVisible = false
                task { flushCheckpoint(); dismiss() }
            }) { Text(stringResource(R.string.rc25_break_leave)) } },
        )
        if (bookmarksVisible) BookmarkDialog()
        viewedIllustration?.let { image -> OnlineIllustrationViewer(image) { viewedIllustration = null } }
        }
    }

    @Composable
    private fun BookmarkDialog() {
        val current = page
        val anchor = latest?.takeIf { it.chapterUrl == current?.position?.chapterUrl }
        val directoryUrls = remember(chapters) { chapters.map { it.url }.toSet() }
        AlertDialog(
            onDismissRequest = { if (!bookmarkBusy) bookmarksVisible = false },
            title = { Text(stringResource(R.string.tsubaki_online_bookmarks)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(enabled = !bookmarkBusy && !busy && !directoryVisible &&
                        current != null && anchor != null && bookmarkKey != null, onClick = {
                        val position = requireNotNull(anchor)
                        val title = requireNotNull(current).title
                        bookmarkTask {
                            val key = requireNotNull(bookmarkKey)
                            withContext(Dispatchers.IO) { bookmarkStore.add(key, title, position) }
                            reloadBookmarks()
                        }
                    }) { Text(stringResource(R.string.tsubaki_online_bookmark_add)) }
                    if (bookmarkBusy) Text(stringResource(R.string.tsubaki_legado_loading))
                    if (bookmarkFailed) {
                        Text(stringResource(R.string.tsubaki_online_bookmark_error),
                            color = MaterialTheme.colorScheme.error)
                        TextButton(enabled = !bookmarkBusy, onClick = { bookmarkTask { reloadBookmarks() } }) {
                            Text(stringResource(R.string.tsubaki_online_retry))
                        }
                    }
                    if (!bookmarkBusy && !bookmarkFailed && bookmarks.isEmpty()) {
                        Text(stringResource(R.string.tsubaki_online_bookmark_empty))
                    }
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                        itemsIndexed(bookmarks, key = { _, item -> item.id }) { _, item ->
                            val available = item.chapterUrl in directoryUrls &&
                                (!cachedOnly || item.chapterUrl in offlineAvailable)
                            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                                Text(item.chapterTitle.ifBlank {
                                    stringResource(R.string.tsubaki_online_bookmark_untitled)
                                }, style = MaterialTheme.typography.titleSmall)
                                item.block?.let {
                                    Text(stringResource(R.string.tsubaki_online_bookmark_block, it + 1),
                                        style = MaterialTheme.typography.bodySmall)
                                }
                                if (!available) Text(stringResource(R.string.tsubaki_online_bookmark_unavailable),
                                    color = MaterialTheme.colorScheme.error)
                                TextButton(enabled = available && !bookmarkBusy && !busy,
                                    onClick = { jumpBookmark(item) }) {
                                    Text(stringResource(R.string.tsubaki_online_locate_apply))
                                }
                                TextButton(enabled = !bookmarkBusy && !busy, onClick = {
                                    bookmarkTask {
                                        val key = requireNotNull(bookmarkKey)
                                        withContext(Dispatchers.IO) { bookmarkStore.remove(key, item.id) }
                                        reloadBookmarks()
                                    }
                                }) { Text(stringResource(R.string.tsubaki_online_bookmark_remove)) }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = !bookmarkBusy, onClick = { bookmarksVisible = false }) {
                    Text(stringResource(android.R.string.ok))
                }
            },
        )
    }

    @Composable
    private fun IllustrationBlock(loader: OnlineNovelIllustrations, url: String, onView: (Bitmap) -> Unit) {
        var bitmap by remember(loader, url) { mutableStateOf<Bitmap?>(null) }
        var error by remember(loader, url) { mutableStateOf(false) }
        var attempt by remember(loader, url) { mutableIntStateOf(0) }
        val owner = viewLifecycleOwner
        LaunchedEffect(loader, url, attempt, owner) {
            owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                if (bitmap != null) return@repeatOnLifecycle
                error = false
                try {
                    bitmap = loader.load(url)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    error = true
                }
            }
        }
        val image = bitmap
        if (image != null) {
            val description = stringResource(R.string.tsubaki_online_illustration)
            val rendered = remember(image) { image.asImageBitmap() }
            Image(rendered, contentDescription = description,
                modifier = Modifier.fillMaxWidth().heightIn(max = 600.dp).clickable { onView(image) },
                contentScale = ContentScale.Fit)
        } else if (error) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.tsubaki_online_image_failed), Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.tsubaki_online_retry)) }
            }
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.padding(8.dp))
                Text(stringResource(R.string.tsubaki_online_image_loading))
            }
        }
    }

    companion object {
        private const val ARG_SOURCE = "source"
        private const val ARG_SOURCE_FINGERPRINT = "source_fingerprint"
        private const val ARG_BOOK = "book"
        private const val ARG_TITLE = "title"
        private const val ARG_VARIABLES = "variables"
        private const val ARG_CACHED_ONLY = "cached_only"
        private const val STATE_CHAPTER = "chapter"
        private const val STATE_OFFSET = "offset"
        private const val STATE_BLOCK = "block"
        private const val STATE_CACHED_ONLY = "cached_only_state"

        internal fun newInstance(source: LegadoSourcePreflight.Inspection, seed: LegadoCssReader.Book, cachedOnly: Boolean = false, expectedSourceFingerprint: String? = null): OnlineNovelReaderDialog {
            require(source.url.length <= 8192 && seed.url.length <= 8192)
            require(seed.variables.entries.sumOf { it.key.length + it.value.length } <= 24_000)
            return OnlineNovelReaderDialog().apply {
                arguments = Bundle().apply {
                    putBoolean(ARG_CACHED_ONLY, cachedOnly)
                    putString(ARG_SOURCE, source.url)
                    putString(ARG_SOURCE_FINGERPRINT, expectedSourceFingerprint)
                    putString(ARG_BOOK, seed.url)
                    putString(ARG_TITLE, seed.title.take(2000))
                    putBundle(ARG_VARIABLES, Bundle().apply {
                        seed.variables.forEach { (key, value) -> putString(key, value) }
                    })
                }
            }
        }
    }
}

/** Labeled icons remain understandable without relying on glyph recognition. */
@Composable
private fun OnlineReaderToolLabel(@DrawableRes icon: Int, @StringRes label: Int) {
    Icon(painterResource(icon), contentDescription = null)
    Spacer(Modifier.width(6.dp))
    Text(stringResource(label))
}

@Composable
private fun OnlineChapterDock(
    compact: Boolean,
    previousEnabled: Boolean,
    nextEnabled: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        if (compact) {
            ReaderActionRow(compact = true) {
                OutlinedButton(enabled = previousEnabled, onClick = onPrevious) {
                    Text(stringResource(R.string.tsubaki_online_previous))
                }
                Button(enabled = nextEnabled, onClick = onNext) {
                    Text(stringResource(R.string.tsubaki_online_next))
                }
            }
        } else {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(modifier = Modifier.weight(1f), enabled = previousEnabled, onClick = onPrevious) {
                    Text(stringResource(R.string.tsubaki_online_previous), textAlign = TextAlign.Center)
                }
                Button(modifier = Modifier.weight(1f), enabled = nextEnabled, onClick = onNext) {
                    Text(stringResource(R.string.tsubaki_online_next), textAlign = TextAlign.Center)
                }
            }
        }
    }
}
