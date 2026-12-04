package org.koitharu.kotatsu.legado

import android.content.ComponentCallbacks2
import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koitharu.kotatsu.R
import org.koitharu.kotatsu.comic.source.ComicPage
import org.koitharu.kotatsu.comic.source.ComicImageRetryPolicy
import org.koitharu.kotatsu.comic.source.ComicNetworkRecovery
import org.koitharu.kotatsu.comic.source.ComicNetworkUnavailableException
import org.koitharu.kotatsu.comic.source.ComicFailedPage
import kotlinx.coroutines.flow.collect
import org.koitharu.kotatsu.search.ui.multi.labelRes
import org.koitharu.kotatsu.comic.source.ComicPageContentLoader
import org.koitharu.kotatsu.comic.source.cache.ComicPageCacheKey
import org.koitharu.kotatsu.comic.source.cache.ComicPageDiskCache
import org.koitharu.kotatsu.comic.source.cache.ComicOfflineAuditProgress
import org.koitharu.kotatsu.comic.source.cache.ComicOfflineAuditReport
import org.koitharu.kotatsu.comic.source.cache.ComicOfflineChapterStore
import org.koitharu.kotatsu.comic.source.cache.ComicOfflineDownloadCoordinator
import org.koitharu.kotatsu.comic.source.cache.ComicOfflineDownloadProgress
import kotlin.coroutines.coroutineContext

/** Consent to the exact chapter image list precedes entry; validated encoded pages use the bounded shared disk LRU. */
@Composable
internal fun MangaWorkshopReader(
    chapter: MangaWorkshopOnline.Chapter,
    comicPages: List<ComicPage>,
    pageContentLoader: ComicPageContentLoader?,
    diskCache: ComicPageDiskCache,
    offlineStore: ComicOfflineChapterStore,
    initialIndex: Int,
    registry: MangaWorkshopRegistry?,
    entry: MangaWorkshopRegistry.Entry?,
    savedBook: MangaWorkshopRegistry.Book?,
    rightToLeft: Boolean,
    onRightToLeftChange: (Boolean) -> Unit,
    autoSave: Boolean,
    onAutoSaveChange: (Boolean) -> Unit,
    canOpenPreviousChapter: Boolean = false,
    canOpenNextChapter: Boolean = false,
    onChapterBoundary: (Int) -> Unit = {},
    offlineOnly: Boolean = false,
    offlineChapterId: String? = null,
    offlineWorkUrl: String? = null,
    offlineWorkTitle: String? = null,
    offlineChapterTitle: String? = null,
    offlineChapterOrdinal: Int = 0,
    customSourceScope: String? = null,
    checkCustomSource: (suspend () -> Unit)? = null,
    onCustomDecodedPage: (suspend (ComicPage) -> Unit)? = null,
    onClose: (Int) -> Unit,
) {
    require(comicPages.size == chapter.pages.size) { "Comic page metadata is out of sync" }
    require(!offlineOnly || offlineChapterId != null) { "Offline reader requires a catalog chapter ID" }
    require((customSourceScope == null) == (checkCustomSource == null))
    require(customSourceScope == null || (!offlineOnly && entry == null && registry == null && savedBook == null))
    val cacheScope = remember(entry, offlineChapterId, customSourceScope) {
        customSourceScope ?: entry?.let { "${it.id}\n${it.raw}\n${it.cdn}" } ?: "offline:${offlineChapterId.orEmpty()}"
    }
    val appContext = LocalContext.current.applicationContext
    val swipeThresholdPx = with(LocalDensity.current) { ComicPageNavigation.DEFAULT_SWIPE_THRESHOLD_DP.dp.toPx() }
    val cache = remember(chapter, cacheScope) {
        MangaReaderCache<MangaWorkshopOnline.PagePreview>(16L * 1024 * 1024, 2) {
            it.cacheWeight
        }
    }
    // Same-page misses share a keyed gate; different pages can decode at most two images at once.
    val requestGate = remember(chapter, cacheScope) { IllustrationLoadGate<String>(parallelism = 2) }
    // Lazy strip tiles are decoded one at a time; each tile is released when its item leaves composition.
    val tileDecodeGate = remember(chapter, cacheScope) { IllustrationLoadGate<String>(parallelism = 1) }
    var index by remember(chapter, savedBook, initialIndex, offlineChapterId) {
        mutableIntStateOf(
            if (offlineOnly || customSourceScope != null) initialIndex.coerceIn(chapter.pages.indices)
            else requireNotNull(registry).initialPageIndex(savedBook, chapter, initialIndex),
        )
    }
    var retry by remember(chapter, cacheScope, offlineOnly) { mutableIntStateOf(0) }
    var loaded by remember(chapter, cacheScope, offlineOnly) { mutableStateOf<Pair<Int, MangaWorkshopOnline.PagePreview>?>(null) }
    var failure by remember(chapter, cacheScope, offlineOnly) { mutableStateOf<ComicFailedPage?>(null) }
    var network by remember(chapter, cacheScope, offlineOnly) { mutableStateOf(ComicNetworkRecovery()) }
    LaunchedEffect(chapter, cacheScope, offlineOnly, appContext) {
        if (!offlineOnly) {
            observeComicConnectivity(appContext).collect { available ->
                network = network.observe(available)
            }
        }
    }
    LaunchedEffect(network, failure, index, retry, offlineOnly) {
        val failedPage = failure
        if (!offlineOnly && failedPage != null && network.shouldResume(failedPage, index, retry)) {
            retry++
        }
    }
    var prefetch by remember(chapter) { mutableStateOf(false) }
    var prefetchPrevious by remember(chapter) { mutableStateOf(false) }
    var prefetchDepth by remember(chapter) { mutableIntStateOf(1) }
    var saving by remember { mutableStateOf(false) }
    var progressStatus by remember { mutableStateOf<Int?>(null) }
    var progress by remember { mutableStateOf(savedBook) }
    val offlineJob = remember { mutableStateOf<Job?>(null) }
    val readerScope = rememberCoroutineScope()
    var offlineSnapshot by remember(chapter, cacheScope) {
        mutableStateOf<org.koitharu.kotatsu.comic.source.cache.ComicOfflineChapterSnapshot?>(null)
    }
    var offlineProgress by remember(chapter, cacheScope) {
        mutableStateOf<ComicOfflineDownloadProgress?>(null)
    }
    var offlineDownloading by remember(chapter, cacheScope) { mutableStateOf(false) }
    var offlineError by remember(chapter, cacheScope) { mutableStateOf(false) }
    // Auditing covers the whole offline library, so its state survives chapter navigation.
    var offlineAuditing by remember { mutableStateOf(false) }
    var offlineAuditError by remember { mutableStateOf(false) }
    var offlineAuditCancelled by remember { mutableStateOf(false) }
    var offlineAuditProgress by remember { mutableStateOf<ComicOfflineAuditProgress?>(null) }
    var offlineAuditReport by remember { mutableStateOf<ComicOfflineAuditReport?>(null) }
    val offlineAuditJob = remember { mutableStateOf<Job?>(null) }
    var offlineResumeReady by remember(chapter, cacheScope, offlineOnly) { mutableStateOf(!offlineOnly) }
    var offlineDeleteConfirm by remember(chapter, cacheScope) { mutableStateOf(false) }

    var persistedOfflineChapterId by remember(chapter, cacheScope, offlineChapterId) {
        mutableStateOf(offlineChapterId)
    }
    suspend fun ensureOfflineCatalogEntry(): String {
        val workUrl = requireNotNull(offlineWorkUrl) { "Offline catalog work URL is missing" }
        val workTitle = requireNotNull(offlineWorkTitle) { "Offline catalog work title is missing" }
        val chapterTitle = requireNotNull(offlineChapterTitle) { "Offline catalog chapter title is missing" }
        val registeredId = withContext(Dispatchers.IO) {
            offlineStore.registerChapter(
                pages = comicPages,
                sourceScope = cacheScope,
                workUrl = workUrl,
                workTitle = workTitle,
                chapterTitle = chapterTitle,
                chapterOrdinal = offlineChapterOrdinal,
            )
        }
        persistedOfflineChapterId = registeredId
        return registeredId
    }

    LaunchedEffect(
        chapter, cacheScope, offlineOnly, offlineWorkUrl, offlineWorkTitle, offlineChapterTitle, offlineChapterOrdinal,
    ) {
        if (offlineOnly) {
            offlineSnapshot = null
            return@LaunchedEffect
        }
        try {
            val snapshot = withContext(Dispatchers.IO) { offlineStore.snapshot(comicPages, cacheScope) }
            // Browsing alone must not consume a chapter slot or evict an existing offline copy.
            // Existing cached pages are indexed on open; a new chapter is indexed when download starts.
            offlineSnapshot = if (snapshot.downloadedPages > 0) {
                ensureOfflineCatalogEntry()
                withContext(Dispatchers.IO) { offlineStore.snapshot(comicPages, cacheScope) }
            } else {
                snapshot
            }
            offlineError = false
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            offlineSnapshot = null
            offlineError = true
        }
    }
    LaunchedEffect(chapter, cacheScope, offlineOnly, offlineChapterId, initialIndex) {
        if (!offlineOnly) {
            offlineResumeReady = true
            return@LaunchedEffect
        }
        offlineResumeReady = false
        try {
            val preferredIndex = index
            val nearest = withContext(Dispatchers.IO) {
                offlineStore.findNearestVerifiedOfflinePage(
                    chapterId = requireNotNull(offlineChapterId),
                    preferredIndex = preferredIndex,
                )
            }
            if (nearest != null && nearest != index) index = nearest
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The normal page loader reports a readable error if no intact page can be resumed.
        }
        offlineResumeReady = true
    }
    LaunchedEffect(loaded, index, persistedOfflineChapterId) {
        val chapterId = persistedOfflineChapterId ?: return@LaunchedEffect
        // Only persist a page after its image passed integrity verification and decoded.
        if (loaded?.first != index) return@LaunchedEffect
        try {
            withContext(Dispatchers.IO) {
                offlineStore.checkpointOfflinePage(chapterId, index)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Reading remains available if a progress checkpoint cannot be written.
        }
    }
    DisposableEffect(chapter, cacheScope) {
        onDispose { offlineJob.value?.cancel() }
    }

    suspend fun ensureSourceAvailable() {
        if (!offlineOnly) {
            if (checkCustomSource != null) checkCustomSource()
            else withContext(Dispatchers.IO) {
                requireNotNull(registry).requireEnabled(requireNotNull(entry))
            }
        }
    }

    suspend fun load(page: Int, allowRetry: Boolean = false): MangaWorkshopOnline.PagePreview {
        val comicPage = comicPages.getOrNull(page) ?: error("Comic page is no longer available")
        val requestKey = ComicPageCacheKey.create(comicPage, cacheScope)

        // Keep both cache lookups inside the per-page gate. A waiter rechecks memory/disk state
        // after the active miss completes instead of issuing the same network request again.
        return requestGate.withKey(requestKey) {
            ensureSourceAvailable()
            cache.get(page)?.let { return@withKey it }

            var image: MangaWorkshopOnline.PagePreview? = null
            try {
                val offline = withContext(Dispatchers.IO) {
                    if (offlineOnly) {
                        offlineStore.readOfflinePage(requireNotNull(offlineChapterId), page)
                    } else {
                        offlineStore.readPage(comicPage, comicPages.size, cacheScope)
                    }
                }
                if (offline != null) {
                    val asset = withContext(Dispatchers.Default) {
                        ComicPageAsset.fromBytes(offline.mime, offline.bytes)
                    }
                    image = requestGate.withDecodePermit {
                        MangaWorkshopOnline.decodePagePreview(asset, maxSide = 2048)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Online mode may fall back to the disposable cache or source; offline mode never does.
            }

            if (image == null && !offlineOnly) try {
                val cached = diskCache.get(comicPage, cacheScope)
                if (cached != null) {
                    val asset = withContext(Dispatchers.Default) {
                        ComicPageAsset.fromBytes(cached.mime, cached.bytes)
                    }
                    image = requestGate.withDecodePermit {
                        MangaWorkshopOnline.decodePagePreview(asset, maxSide = 2048)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Invalid or unreadable disk entries are treated as misses and replaced after a fetch.
            }

            if (image == null && !offlineOnly) {
                val asset = ComicImageRetryPolicy.load(allowRetry = allowRetry) {
                    ensureSourceAvailable()
                    if (network.online == false) throw ComicNetworkUnavailableException()
                    val content = requireNotNull(pageContentLoader?.load(comicPage)) {
                        "Comic source did not provide page content"
                    }
                    MangaWorkshopOnline.readComicPageAsset(content)
                }
                val decoded = requestGate.withDecodePermit {
                    MangaWorkshopOnline.decodePagePreview(asset, maxSide = 2048)
                }
                coroutineContext.ensureActive()
                ensureSourceAvailable()
                try {
                    diskCache.put(comicPage, cacheScope, asset.mime, asset.bytes)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // A full or unavailable cache must not prevent the current page from displaying.
                }
                image = decoded
            }

            coroutineContext.ensureActive()
            ensureSourceAvailable()
            val result = requireNotNull(image) { "Offline page is missing or failed integrity verification" }
            cache.put(page, result)
            result
        }
    }

    LaunchedEffect(chapter, cacheScope, offlineOnly, index, retry, offlineResumeReady) {
        if (offlineOnly && !offlineResumeReady) return@LaunchedEffect
        loaded = null
        failure = null
        progressStatus = null
        val selected = index
        val selectedRetry = retry
        val startedAtEpoch = network.reconnectEpoch
        try {
            val image = load(selected, allowRetry = true)
            coroutineContext.ensureActive()
            if (selected == index && selectedRetry == retry) loaded = selected to image
        } catch (e: CancellationException) { throw e }
        catch (error: Exception) {
            coroutineContext.ensureActive()
            if (selected == index && selectedRetry == retry) {
                failure = ComicFailedPage(selected, selectedRetry, startedAtEpoch, ComicImageRetryPolicy.classify(error))
            }
        }
    }

    // Keep navigation disabled while committing a checkpoint: avoid out-of-order page writes.
    LaunchedEffect(loaded, autoSave, offlineOnly) {
        if (offlineOnly) return@LaunchedEffect
        val page = loaded?.first ?: return@LaunchedEffect
        val book = progress ?: return@LaunchedEffect
        if (!autoSave || page != index) return@LaunchedEffect
        saving = true
        try {
            progress = withContext(Dispatchers.IO) {
                requireNotNull(registry).checkpoint(requireNotNull(entry), book, chapter, page)
            }
            progressStatus = R.string.rc41e5_saved
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { progressStatus = R.string.rc41e5_save_error }
        finally { saving = false }
    }

    // Custom-source checkpoints are only written for the displayed, decoded page.
    val customCheckpoint by rememberUpdatedState(onCustomDecodedPage)
    LaunchedEffect(loaded, customSourceScope, onCustomDecodedPage != null) {
        val page = loaded?.first ?: return@LaunchedEffect
        val checkpoint = customCheckpoint ?: return@LaunchedEffect
        if (offlineOnly || customSourceScope == null || page != index) return@LaunchedEffect
        saving = true
        try {
            ensureSourceAvailable()
            checkpoint(comicPages[page])
            progressStatus = R.string.rc41e5_saved
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { progressStatus = R.string.rc41e5_save_error }
        finally { saving = false }
    }

    // One prefetch coroutine loads nearest pages first and awaits each request before starting
    // the next. This caps prefetch network concurrency at one and is cancelled on navigation.
    LaunchedEffect(chapter, index, loaded, prefetch, prefetchPrevious, prefetchDepth) {
        if (loaded?.first != index) return@LaunchedEffect
        val targets = ComicPrefetchPlan.indices(
            currentIndex = index,
            pageCount = chapter.pages.size,
            previousDepth = if (prefetchPrevious) prefetchDepth else 0,
            nextDepth = if (prefetch) prefetchDepth else 0,
        )
        ComicPrefetchPlan.runSequentially(targets) { target ->
            coroutineContext.ensureActive()
            try { load(target) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                // A failed prefetch never changes displayed-page state; later targets may still load.
            }
        }
    }

    DisposableEffect(cache, appContext) {
        val callbacks = object : ComponentCallbacks2 {
            override fun onTrimMemory(level: Int) {
                ComicMemoryPressurePolicy.targetBytes(level)?.let(cache::trimToBytes)
            }

            override fun onLowMemory() {
                cache.clear()
            }

            override fun onConfigurationChanged(newConfig: Configuration) = Unit
        }
        appContext.registerComponentCallbacks(callbacks)
        onDispose {
            appContext.unregisterComponentCallbacks(callbacks)
            cache.clear()
        }
    }

    Dialog(onDismissRequest = { if (!saving) onClose(index) },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.rc41e2_page, index + 1, chapter.pages.size))
                    TextButton(enabled = !saving, onClick = { onRightToLeftChange(!rightToLeft) }) {
                        Text(
                            stringResource(
                                R.string.rc43g_direction_toggle,
                                stringResource(
                                    if (rightToLeft) R.string.rc43g_direction_rtl
                                    else R.string.rc43g_direction_ltr,
                                ),
                            ),
                        )
                    }
                    TextButton(enabled = !saving, onClick = { onClose(index) }) {
                        Text(stringResource(R.string.rc41e5_close))
                    }
                }
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth().background(Color.Black)
                        .pointerInput(index, saving, rightToLeft, chapter.pages.size, swipeThresholdPx,
                            canOpenPreviousChapter, canOpenNextChapter, onChapterBoundary) {
                            var dragDistance = 0f
                            detectHorizontalDragGestures(
                                onDragStart = { _ -> dragDistance = 0f },
                                onHorizontalDrag = { _, dragAmount -> dragDistance += dragAmount },
                                onDragEnd = {
                                    if (!saving) {
                                        val target = ComicPageNavigation.targetIndex(
                                            currentIndex = index,
                                            pageCount = chapter.pages.size,
                                            dragDistancePx = dragDistance,
                                            thresholdPx = swipeThresholdPx,
                                            rightToLeft = rightToLeft,
                                        )
                                        if (target != null) {
                                            index = target
                                        } else {
                                            val chapterDelta = ComicPageNavigation.chapterDelta(
                                                currentIndex = index,
                                                pageCount = chapter.pages.size,
                                                dragDistancePx = dragDistance,
                                                thresholdPx = swipeThresholdPx,
                                                rightToLeft = rightToLeft,
                                            )
                                            if (chapterDelta == -1 && canOpenPreviousChapter ||
                                                chapterDelta == 1 && canOpenNextChapter) {
                                                onChapterBoundary(chapterDelta)
                                            }
                                        }
                                    }
                                },
                                onDragCancel = { dragDistance = 0f },
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    val current = loaded?.takeIf { it.first == index }?.second
                    when (current) {
                        is MangaWorkshopOnline.PagePreview.BitmapPage -> Image(
                            bitmap = current.image.bitmap.asImageBitmap(),
                            contentDescription = stringResource(R.string.rc41e2_page, index + 1, chapter.pages.size),
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Fit,
                        )
                        is MangaWorkshopOnline.PagePreview.TiledPage -> MangaWorkshopStripTiles(
                            preview = current,
                            decodeGate = tileDecodeGate,
                        )
                        null -> {
                            val pageFailure = failure?.takeIf { it.page == index && it.attempt == retry }?.reason
                            if (pageFailure != null) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(stringResource(R.string.rc41e2_error), color = Color.White,
                                        modifier = Modifier.padding(16.dp))
                                    Text(stringResource(pageFailure.labelRes()), color = Color.White,
                                        modifier = Modifier.padding(horizontal = 16.dp))
                                    Button(onClick = { retry++ }) { Text(stringResource(R.string.rc41e5_retry)) }
                                }
                            } else {
                                CircularProgressIndicator()
                            }
                        }
                    }
                }
                if (!offlineOnly) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = prefetch, onCheckedChange = { prefetch = it }, enabled = !saving)
                    Text(stringResource(R.string.rc43c_prefetch_next), style = MaterialTheme.typography.bodySmall)
                }
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = prefetchPrevious, onCheckedChange = { prefetchPrevious = it }, enabled = !saving)
                    Text(stringResource(R.string.rc43c_prefetch_previous), style = MaterialTheme.typography.bodySmall)
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.rc43c_prefetch_depth, prefetchDepth),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    for (depth in 1..ComicPrefetchPlan.MAX_DEPTH) {
                        TextButton(
                            enabled = !saving,
                            onClick = { prefetchDepth = depth },
                        ) {
                            Text(if (prefetchDepth == depth) "[$depth]" else depth.toString())
                        }
                    }
                }
                Text(
                    stringResource(R.string.rc43c_prefetch_serial),
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val completed = if (offlineDownloading) {
                        offlineProgress?.downloadedPages ?: offlineSnapshot?.downloadedPages ?: 0
                    } else offlineSnapshot?.downloadedPages ?: 0
                    val total = offlineSnapshot?.totalPages ?: comicPages.size
                    Text(
                        if (offlineSnapshot?.isComplete == true) {
                            stringResource(R.string.rc43j_offline_ready)
                        } else {
                            stringResource(
                                R.string.rc43j_offline_status,
                                completed,
                                total,
                                (offlineProgress?.downloadedBytes ?: offlineSnapshot?.totalBytes ?: 0L) / (1024L * 1024L),
                            )
                        },
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    if (offlineDownloading) {
                        TextButton(onClick = { offlineJob.value?.cancel() }) {
                            Text(stringResource(R.string.rc43j_pause_download))
                        }
                    } else if (offlineSnapshot?.isComplete == true) {
                        TextButton(onClick = { offlineDeleteConfirm = true }) {
                            Text(stringResource(R.string.rc43j_delete_download))
                        }
                    } else {
                        Button(
                            enabled = !saving && offlineSnapshot != null,
                            onClick = {
                                offlineJob.value = readerScope.launch {
                                    offlineDownloading = true
                                    offlineError = false
                                    offlineProgress = null
                                    try {
                                        ensureOfflineCatalogEntry()
                                        offlineSnapshot = withContext(Dispatchers.IO) {
                                            offlineStore.snapshot(comicPages, cacheScope)
                                        }
                                        val result = ComicOfflineDownloadCoordinator(offlineStore).downloadChapter(
                                            pages = comicPages,
                                            sourceScope = cacheScope,
                                            ensurePage = { page ->
                                                val pageKey = ComicPageCacheKey.create(page, cacheScope)
                                                requestGate.withKey(pageKey) {
                                                    val existing = withContext(Dispatchers.IO) {
                                                        offlineStore.readPage(page, comicPages.size, cacheScope)
                                                    }
                                                    if (existing == null) {
                                                        ensureSourceAvailable()
                                                        val content = requireNotNull(pageContentLoader?.load(page)) {
                                                            "Comic source cannot provide an offline page response"
                                                        }
                                                        val asset = MangaWorkshopOnline.readComicPageAsset(content)
                                                        ensureSourceAvailable()
                                                        withContext(Dispatchers.IO) {
                                                            offlineStore.putPage(
                                                                page = page,
                                                                pageCount = comicPages.size,
                                                                sourceScope = cacheScope,
                                                                mime = asset.mime,
                                                                bytes = asset.bytes,
                                                            )
                                                        }
                                                    }
                                                }
                                            },
                                            onProgress = { offlineProgress = it },
                                        )
                                        offlineSnapshot = result
                                    } catch (e: CancellationException) {
                                        offlineSnapshot = withContext(NonCancellable + Dispatchers.IO) {
                                            offlineStore.snapshot(comicPages, cacheScope)
                                        }
                                        throw e
                                    } catch (_: Exception) {
                                        offlineError = true
                                        offlineSnapshot = withContext(Dispatchers.IO) {
                                            offlineStore.snapshot(comicPages, cacheScope)
                                        }
                                    } finally {
                                        offlineDownloading = false
                                        offlineJob.value = null
                                    }
                                }
                            },
                        ) {
                            Text(
                                stringResource(
                                    if ((offlineSnapshot?.downloadedPages ?: 0) > 0) {
                                        R.string.rc43j_resume_download
                                    } else R.string.rc43j_download_chapter,
                                ),
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        enabled = !saving && !offlineDownloading && !offlineAuditing,
                        onClick = {
                            offlineAuditJob.value = readerScope.launch {
                                offlineAuditing = true
                                offlineAuditCancelled = false
                                offlineAuditError = false
                                offlineAuditProgress = null
                                offlineAuditReport = null
                                try {
                                    val report = offlineStore.auditAndRepairCancellable { update ->
                                        offlineAuditProgress = update
                                    }
                                    offlineAuditReport = report
                                    offlineSnapshot = withContext(Dispatchers.IO) {
                                        offlineStore.snapshot(comicPages, cacheScope)
                                    }
                                    offlineAuditProgress = null
                                } catch (e: CancellationException) {
                                    offlineAuditCancelled = true
                                    try {
                                        offlineSnapshot = withContext(NonCancellable + Dispatchers.IO) {
                                            offlineStore.snapshot(comicPages, cacheScope)
                                        }
                                    } catch (_: Exception) {
                                        offlineAuditError = true
                                    }
                                    throw e
                                } catch (_: Exception) {
                                    offlineAuditError = true
                                } finally {
                                    offlineAuditing = false
                                    offlineAuditJob.value = null
                                }
                            }
                        },
                    ) {
                        Text(stringResource(R.string.rc43l_verify_repair))
                    }
                    if (offlineAuditing) {
                        TextButton(onClick = { offlineAuditJob.value?.cancel() }) {
                            Text(stringResource(R.string.rc43y_cancel_audit))
                        }
                    }
                }
                offlineAuditProgress?.takeIf { offlineAuditing || offlineAuditCancelled }?.let { progress ->
                    Text(
                        stringResource(
                            R.string.rc43y_audit_progress,
                            progress.processedChapters,
                            progress.totalChapters,
                            progress.removedCorruptPages,
                            progress.removedOrphanFiles,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                }
                if (offlineAuditCancelled) {
                    Text(
                        stringResource(R.string.rc43y_audit_cancelled),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                }
                offlineAuditReport?.let { report ->
                    Text(
                        stringResource(
                            R.string.rc43l_audit_result,
                            report.chaptersScanned,
                            report.verifiedPages,
                            report.removedCorruptPages,
                            report.removedOrphanFiles,
                            report.unreadableManifests,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                }
                if (offlineAuditError) {
                    Text(
                        stringResource(R.string.rc43x_audit_error),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                }
                if (offlineError) {
                    Text(
                        stringResource(R.string.rc43j_download_error),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                }
                if (offlineDeleteConfirm) {
                    AlertDialog(
                        onDismissRequest = { offlineDeleteConfirm = false },
                        title = { Text(stringResource(R.string.rc43j_delete_title)) },
                        text = { Text(stringResource(R.string.rc43j_delete_message)) },
                        confirmButton = {
                            TextButton(onClick = {
                                offlineDeleteConfirm = false
                                readerScope.launch {
                                    withContext(Dispatchers.IO) {
                                        offlineStore.deleteChapter(
                                            sourceId = comicPages.first().sourceId,
                                            chapterUrl = chapter.url,
                                            sourceScope = cacheScope,
                                        )
                                    }
                                    offlineSnapshot = withContext(Dispatchers.IO) {
                                        offlineStore.snapshot(comicPages, cacheScope)
                                    }
                                    offlineProgress = null
                                }
                            }) { Text(stringResource(android.R.string.ok)) }
                        },
                        dismissButton = {
                            TextButton(onClick = { offlineDeleteConfirm = false }) {
                                Text(stringResource(android.R.string.cancel))
                            }
                        },
                    )
                }
                }
                if (savedBook != null && !offlineOnly) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = autoSave, onCheckedChange = onAutoSaveChange, enabled = !saving)
                    Text(stringResource(R.string.rc41e5_autosave), style = MaterialTheme.typography.bodySmall)
                }
                progressStatus?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 12.dp)) }
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(
                        enabled = !saving && (index > 0 || canOpenPreviousChapter),
                        onClick = {
                            if (index > 0) index-- else if (canOpenPreviousChapter) onChapterBoundary(-1)
                        },
                    ) {
                        Text(stringResource(
                            if (index == 0 && canOpenPreviousChapter) R.string.rc43i_previous_chapter
                            else R.string.rc41b_previous,
                        ))
                    }
                    TextButton(
                        enabled = !saving && (index + 1 < chapter.pages.size || canOpenNextChapter),
                        onClick = {
                            if (index + 1 < chapter.pages.size) index++
                            else if (canOpenNextChapter) onChapterBoundary(1)
                        },
                    ) {
                        Text(stringResource(
                            if (index + 1 == chapter.pages.size && canOpenNextChapter) R.string.rc43i_next_chapter
                            else R.string.rc38d_next,
                        ))
                    }
                }
            }
        }
    }
}


/** Visible tiles only are decoded; leaving the LazyColumn item cancels work and releases its bitmap. */
@Composable
private fun MangaWorkshopStripTiles(
    preview: MangaWorkshopOnline.PagePreview.TiledPage,
    decodeGate: IllustrationLoadGate<String>,
) {
    key(preview.asset) {
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(preview.plan.tiles, key = { it.index }) { tile ->
                var bitmap by remember(preview.asset, tile.index) { mutableStateOf<Bitmap?>(null) }
                var failed by remember(preview.asset, tile.index) { mutableStateOf(false) }
                var retry by remember(preview.asset, tile.index) { mutableIntStateOf(0) }

                LaunchedEffect(preview.asset, tile.index, retry) {
                    failed = false
                    try {
                        val decoded = decodeGate.withDecodePermit {
                            MangaWorkshopOnline.decodePageTile(preview.asset, preview.plan, tile)
                        }
                        try {
                            coroutineContext.ensureActive()
                            bitmap = decoded
                        } catch (e: CancellationException) {
                            if (!decoded.isRecycled) decoded.recycle()
                            throw e
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        failed = true
                    }
                }

                val tileBitmap = bitmap
                if (tileBitmap != null) {
                    DisposableEffect(tileBitmap) {
                        onDispose {
                            if (!tileBitmap.isRecycled) tileBitmap.recycle()
                        }
                    }
                    Image(
                        bitmap = tileBitmap.asImageBitmap(),
                        contentDescription = "Comic strip tile ${tile.index + 1}",
                        modifier = Modifier.fillMaxWidth().aspectRatio(
                            tileBitmap.width.toFloat() / tileBitmap.height.toFloat(),
                        ),
                        contentScale = ContentScale.FillBounds,
                    )
                } else {
                    Box(
                        modifier = Modifier.fillMaxWidth()
                            .aspectRatio(preview.asset.width.toFloat() / tile.height.toFloat())
                            .background(Color.Black),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (failed) {
                            TextButton(onClick = { retry++ }) {
                                Text("分块加载失败，点击重试", color = Color.White)
                            }
                        } else {
                            CircularProgressIndicator()
                        }
                    }
                }
            }
        }
    }
}
