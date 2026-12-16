package io.github.hgwdwi.tsubakireader.next.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.NavigateNext
import androidx.compose.material.icons.filled.NavigateBefore
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import io.github.hgwdwi.tsubakireader.next.source.MangaImageDecoder
import io.github.hgwdwi.tsubakireader.next.source.MangaImageInfo

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MangaReaderScreen(
    initialSession: MangaReaderSession,
    onClose: () -> Unit,
    initialPage: Int? = null,
    onProgress: (MangaReaderSession, Int) -> Unit = { _, _ -> },
    onChapterChanged: ((previous: MangaReaderSession, next: MangaReaderSession, page: Int) -> Unit)? = null,
) {
    val context = LocalContext.current
    val store = remember(context.applicationContext) { MangaReaderStore(context) }
    val offlineStore = remember(context.applicationContext) { MangaOfflineChapterStore(context) }
    // Keep the continuous reader's chapter list alive while the host updates its durable
    // resume target at each Webtoon boundary. A different book/source still creates a new session.
    var session by remember(initialSession.source.id, initialSession.revision, initialSession.bookKey) {
        mutableStateOf(initialSession)
    }
    var mode by remember { mutableStateOf(store.mode()) }
    var position by remember(session.chapterKey) { mutableStateOf(
        if (session.chapterKey == initialSession.chapterKey && initialPage != null) restorePage(initialPage, session.pages.size)
        else store.restore(session)) }
    var continuousSession by remember(session.chapterKey) { mutableStateOf(session) }
    var continuousPosition by remember(session.chapterKey) { mutableStateOf(position) }
    val toolbarSession = if (mode == MangaReadingMode.WEBTOON) continuousSession else session
    val toolbarPosition = if (mode == MangaReadingMode.WEBTOON) continuousPosition else position
    var jump by remember(session.chapterKey) { mutableStateOf<Int?>(null) }
    var jumpDialog by remember { mutableStateOf(false) }
    var jumpText by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var zoom by remember(session.chapterKey, mode) { mutableStateOf(1f) }
    var pan by remember(session.chapterKey, mode) { mutableStateOf(Offset.Zero) }
    var controlsVisible by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    DisposableEffect(store) {
        onDispose { store.dispose() }
    }
    LaunchedEffect(initialSession, mode) {
        // Non-continuous readers follow externally selected chapters immediately. In Webtoon
        // mode the internal continuous list owns the visible chapter until the user changes mode.
        if (mode != MangaReadingMode.WEBTOON && session.chapterKey != initialSession.chapterKey) {
            session = initialSession
        }
    }
    BackHandler { if (!busy) onClose() }

    fun setPosition(index: Int) {
        val requested = restorePage(index, session.pages.size)
        val next = if (mode.isDoublePage) {
            firstPageIndexForSpread(spreadIndexForPage(requested, session.pages.size), session.pages.size)
        } else requested
        if (position != next) {
            position = next
            zoom = 1f
            pan = Offset.Zero
        }
        store.save(session, next)
        continuousSession = session
        continuousPosition = next
        onProgress(session, next)
    }

    fun movePage(direction: Int) {
        val currentSession = toolbarSession
        val currentPosition = toolbarPosition
        val target = if (mode.isDoublePage) {
            val currentSpread = spreadIndexForPage(currentPosition, currentSession.pages.size)
            firstPageIndexForSpread(currentSpread + direction, currentSession.pages.size)
        } else {
            (currentPosition + direction).coerceIn(0, currentSession.pages.lastIndex)
        }
        jump = target
    }

    val readerPageCount = if (mode.isDoublePage) spreadCount(toolbarSession.pages.size) else toolbarSession.pages.size
    val readerPageIndex = if (mode.isDoublePage) spreadIndexForPage(toolbarPosition, toolbarSession.pages.size) else toolbarPosition

    fun switchChapter(index: Int) {
        if (busy || index !in session.chapters.indices) return
        store.cancelPrefetch()
        busy = true
        error = ""
        val previous = if (mode == MangaReadingMode.WEBTOON) continuousSession else session
        scope.launch {
            try {
                val refs = withContext(Dispatchers.IO) {
                    val chapter = previous.chapters[index]
                    val offlineKey = offlineStore.chapterKey(
                        previous.source.id, previous.revision, previous.bookKey, chapter.url
                    )
                    offlineStore.loadPageRefs(offlineKey)
                        ?: previous.engine.loadPages(previous.source, chapter)
                }
                val nextSession = previous.withChapter(index, refs)
                val nextPage = store.restore(nextSession)
                session = nextSession
                continuousSession = nextSession
                continuousPosition = nextPage
                onChapterChanged?.invoke(previous, nextSession, nextPage)
                onProgress(nextSession, nextPage)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "章节加载失败，保留当前章节；可以重试" }
            finally { busy = false }
        }
    }

    LaunchedEffect(session.chapterKey, position, mode) {
        // Invalidate the previous position immediately; the new plan is debounced below.
        store.cancelPrefetch()
        delay(350)
        if (mode != MangaReadingMode.WEBTOON) {
            store.schedulePrefetch(
                session,
                if (mode.isDoublePage && position > 0) position + 1 else position,
            )
        } else {
            store.cancelPrefetch()
        }
    }

    if (jumpDialog) {
        AlertDialog(
            onDismissRequest = { jumpDialog = false },
            title = { Text("跳转页码（1–${toolbarSession.pages.size}）") },
            text = { TextField(value = jumpText, onValueChange = { jumpText = it.take(5).filter(Char::isDigit) },
                singleLine = true, label = { Text("页码") }) },
            confirmButton = {
                TextButton(enabled = (jumpText.toIntOrNull()?.let { it in 1..toolbarSession.pages.size } == true), onClick = {
                    jump = (jumpText.toIntOrNull() ?: 1) - 1
                    zoom = 1f
                    pan = Offset.Zero
                    jumpDialog = false
                }) { Text("跳转") }
            },
            dismissButton = { TextButton(onClick = { jumpDialog = false }) { Text("取消") } }
        )
    }

    Scaffold(
        containerColor = Color.Black,
        contentColor = Color.White,
        topBar = {
            if (controlsVisible) {
                TopAppBar(
                    title = {
                        Column {
                            Text(session.bookTitle, maxLines = 1)
                            Text(toolbarSession.chapter.title,
                                style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    },
                    navigationIcon = {
                        TextButton(onClick = onClose, enabled = !busy) {
                            Icon(Icons.Filled.ArrowBack, contentDescription = null)
                            Text("返回")
                        }
                    },
                    actions = {
                        IconButton(onClick = { controlsVisible = false }) {
                            Icon(Icons.Filled.VisibilityOff, contentDescription = "隐藏工具栏")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color(0xE6161616),
                        titleContentColor = Color.White,
                        navigationIconContentColor = Color.White,
                        actionIconContentColor = Color.White
                    )
                )
            }
        },
        bottomBar = {
            if (controlsVisible) {
                Surface(
                    color = Color(0xE6161616),
                    contentColor = Color.White,
                    tonalElevation = 4.dp
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            TextButton(
                                onClick = { switchChapter(toolbarSession.chapterIndex - 1) },
                                enabled = !busy && toolbarSession.chapterIndex > 0
                            ) {
                                Icon(Icons.Filled.NavigateBefore, contentDescription = null, tint = Color.White)
                                Text("前一列表章", color = Color.White)
                            }
                            TextButton(
                                modifier = Modifier.testTag("manga-reader-page-counter"),
                                onClick = { jumpText = (toolbarPosition + 1).toString(); jumpDialog = true },
                                enabled = !busy
                            ) {
                                Text(
                                    pageCounterLabel(toolbarPosition, toolbarSession.pages.size, mode.isDoublePage),
                                    color = Color.White
                                )
                            }
                            TextButton(
                                onClick = { switchChapter(toolbarSession.chapterIndex + 1) },
                                enabled = !busy && toolbarSession.chapterIndex < toolbarSession.chapters.lastIndex
                            ) {
                                Text("后一列表章", color = Color.White)
                                Icon(Icons.Filled.NavigateNext, contentDescription = null, tint = Color.White)
                            }
                        }
                        Slider(
                            value = readerPageIndex.toFloat(),
                            onValueChange = { jump = it.roundToInt().coerceIn(0, readerPageCount - 1) },
                            valueRange = 0f..(readerPageCount - 1).coerceAtLeast(1).toFloat(),
                            enabled = !busy && readerPageCount > 1,
                            modifier = Modifier.fillMaxWidth().height(28.dp)
                        )
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            MangaReadingMode.entries.forEach { option ->
                                FilterChip(
                                    selected = mode == option,
                                    onClick = {
                                        if (option == MangaReadingMode.WEBTOON) {
                                            continuousSession = session
                                            continuousPosition = position
                                        } else if (mode == MangaReadingMode.WEBTOON) {
                                            session = continuousSession
                                            position = continuousPosition
                                        }
                                        mode = option
                                        store.saveMode(option)
                                        zoom = 1f
                                        pan = Offset.Zero
                                    },
                                    enabled = !busy,
                                    label = { Text(option.label, maxLines = 1) }
                                )
                            }
                        }
                        if (mode != MangaReadingMode.VERTICAL && mode != MangaReadingMode.WEBTOON) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(
                                    onClick = { movePage(-1); zoom = 1f; pan = Offset.Zero },
                                    enabled = readerPageIndex > 0 && !busy
                                ) { Text("上一页", color = Color.White) }
                                TextButton(
                                    onClick = {
                                        zoom = if (zoom >= 3f) 1f else zoom + 1f
                                        if (zoom == 1f) pan = Offset.Zero
                                    }
                                ) {
                                    Icon(Icons.Filled.ZoomIn, contentDescription = null, tint = Color.White)
                                    Text("缩放 ${zoom.toInt()}×", color = Color.White)
                                }
                                TextButton(
                                    onClick = { movePage(1); zoom = 1f; pan = Offset.Zero },
                                    enabled = readerPageIndex < readerPageCount - 1 && !busy
                                ) { Text("下一页", color = Color.White) }
                            }
                        }
                    }
                }
            }
        }
    ) { padding ->
        Box(
            Modifier.fillMaxSize().padding(padding).background(Color.Black)
        ) {
            Column(Modifier.fillMaxSize()) {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(8.dp))
            key(session.chapterKey, mode) {
                if (mode == MangaReadingMode.VERTICAL) {
                    val list = rememberLazyListState(initialFirstVisibleItemIndex = position)
                    LaunchedEffect(list) {
                        snapshotFlow { list.firstVisibleItemIndex }.distinctUntilChanged().collect { setPosition(it) }
                    }
                    LaunchedEffect(jump) { jump?.let { list.scrollToItem(it); jump = null } }
                    LazyColumn(
                        state = list,
                        modifier = Modifier.fillMaxSize().testTag("manga-reader-vertical-list"),
                        userScrollEnabled = !busy && zoom == 1f,
                    ) {
                        items(session.pages.size, key = { session.pages[it].pageNumber }) { index ->
                            ReaderImage(
                                store = store,
                                session = session,
                                index = index,
                                vertical = true,
                                zoom = if (index == position) zoom else 1f,
                                pan = if (index == position) pan else Offset.Zero,
                                transformEnabled = index == position,
                                requestPriority = if (list.layoutInfo.visibleItemsInfo.any { it.index == index }) {
                                    ReaderImageRequestPriority.VISIBLE
                                } else {
                                    ReaderImageRequestPriority.PREFETCH
                                },
                                onTransform = { nextZoom, nextPan ->
                                    zoom = nextZoom
                                    pan = nextPan
                                },
                            )
                        }
                    }
                } else if (mode == MangaReadingMode.WEBTOON) {
                    MangaContinuousReader(
                        store = store,
                        offlineStore = offlineStore,
                        initialSession = session,
                        initialPage = position,
                        activeChapterKey = continuousSession.chapterKey,
                        activePage = continuousPosition,
                        chapterSwitchInProgress = busy,
                        jumpPage = jump,
                        zoom = zoom,
                        pan = pan,
                        onTransform = { nextZoom, nextPan ->
                            zoom = nextZoom
                            pan = nextPan
                        },
                        onJumpHandled = { jump = null },
                        onActivePage = { active, page ->
                            val chapterChanged = continuousSession.chapterKey != active.chapterKey
                            if (chapterChanged || continuousPosition != page) {
                                zoom = 1f
                                pan = Offset.Zero
                            }
                            if (chapterChanged) onChapterChanged?.invoke(continuousSession, active, page)
                            continuousSession = active
                            continuousPosition = page
                            onProgress(active, page)
                        },
                    )
                } else {
                    val pager = rememberPagerState(initialPage = readerPageIndex) { readerPageCount }
                    LaunchedEffect(pager) {
                        // A swipe invalidates stale prefetch before the pager settles on its new page.
                        snapshotFlow { pager.currentPage }.distinctUntilChanged().collect {
                            store.cancelPrefetch()
                        }
                    }
                    LaunchedEffect(pager, mode, session.pages.size) {
                        // Re-map the current logical page when switching between single pages and spreads.
                        // rememberPagerState keeps its old page index when only pageCount changes.
                        pager.scrollToPage(readerPageIndex)
                        snapshotFlow { pager.settledPage }.distinctUntilChanged().collect { page ->
                            setPosition(if (mode.isDoublePage) {
                                firstPageIndexForSpread(page, session.pages.size)
                            } else page)
                        }
                    }
                    LaunchedEffect(jump, mode, session.pages.size) {
                        jump?.let { target ->
                            pager.scrollToPage(if (mode.isDoublePage) {
                                spreadIndexForPage(target, session.pages.size)
                            } else target)
                            jump = null
                        }
                    }
                    HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(),
                        reverseLayout = mode.isRightToLeft, userScrollEnabled = !busy && zoom == 1f) { index ->
                        if (mode.isDoublePage) {
                            MangaDoublePageSpread(
                                store = store,
                                session = session,
                                spreadIndex = index,
                                mode = mode,
                                zoom = zoom,
                                pan = pan,
                                transformEnabled = index == readerPageIndex,
                                requestPriority = if (pager.layoutInfo.visiblePagesInfo.any { it.index == index }) {
                                    ReaderImageRequestPriority.VISIBLE
                                } else {
                                    ReaderImageRequestPriority.PREFETCH
                                },
                                onTransform = { nextZoom, nextPan ->
                                    zoom = nextZoom
                                    pan = nextPan
                                },
                            )
                        } else {
                            ReaderImage(
                                store = store,
                                session = session,
                                index = index,
                                vertical = false,
                                zoom = if (index == position) zoom else 1f,
                                pan = if (index == position) pan else Offset.Zero,
                                transformEnabled = index == position,
                                requestPriority = if (pager.layoutInfo.visiblePagesInfo.any { it.index == index }) {
                                    ReaderImageRequestPriority.VISIBLE
                                } else {
                                    ReaderImageRequestPriority.PREFETCH
                                },
                                onTransform = { nextZoom, nextPan ->
                                    zoom = nextZoom
                                    pan = nextPan
                                },
                            )
                        }
                    }
                }
            }
            }
            if (!controlsVisible) {
                TextButton(
                    onClick = { controlsVisible = true },
                    modifier = Modifier.align(Alignment.TopEnd).padding(10.dp)
                ) {
                    Text("显示工具栏", color = Color.White)
                }
            }
        }
    }
}

private data class MangaContinuousPage(
    val session: MangaReaderSession,
    val pageIndex: Int,
)

@Composable
private fun MangaContinuousReader(
    store: MangaReaderStore,
    offlineStore: MangaOfflineChapterStore,
    initialSession: MangaReaderSession,
    initialPage: Int,
    activeChapterKey: String,
    activePage: Int,
    chapterSwitchInProgress: Boolean,
    jumpPage: Int?,
    zoom: Float,
    pan: Offset,
    onTransform: (Float, Offset) -> Unit,
    onJumpHandled: () -> Unit,
    onActivePage: (MangaReaderSession, Int) -> Unit,
) {
    val pages = remember(initialSession) {
        mutableStateListOf<MangaContinuousPage>().apply {
            initialSession.pages.indices.forEach { add(MangaContinuousPage(initialSession, it)) }
        }
    }
    var nextChapterIndex by remember(initialSession) {
        mutableIntStateOf(initialSession.chapterIndex + 1)
    }
    var loading by remember(initialSession) { mutableStateOf(false) }
    var loadError by remember(initialSession) { mutableStateOf("") }
    var retryToken by remember(initialSession) { mutableIntStateOf(0) }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = restorePage(initialPage, initialSession.pages.size)
    )

    LaunchedEffect(listState, pages.size) {
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collectLatest { visibleIndex ->
                // Stop stale speculative work as soon as the viewport advances.
                store.cancelPrefetch()
                pages.getOrNull(visibleIndex)?.let { item ->
                    store.save(item.session, item.pageIndex)
                    onActivePage(item.session, item.pageIndex)
                    // Scroll changes cancel the previous debounce and keep only the latest page.
                    delay(250)
                    store.schedulePrefetch(item.session, item.pageIndex)
                }
            }
    }

    LaunchedEffect(jumpPage, activeChapterKey, pages.size) {
        val target = jumpPage ?: return@LaunchedEffect
        val globalIndex = pages.indexOfFirst {
            it.session.chapterKey == activeChapterKey && it.pageIndex == target
        }
        if (globalIndex >= 0) {
            listState.animateScrollToItem(globalIndex)
            onJumpHandled()
        }
    }

    fun firstVisiblePage(): MangaContinuousPage? =
        pages.getOrNull(listState.firstVisibleItemIndex) ?: pages.lastOrNull()

    fun lastVisiblePageInChapter(first: MangaContinuousPage): MangaContinuousPage =
        listState.layoutInfo.visibleItemsInfo.asReversed().firstNotNullOfOrNull { info ->
            pages.getOrNull(info.index)?.takeIf {
                it.session.chapterIndex == first.session.chapterIndex
            }
        } ?: first

    // Resolve only one upcoming chapter. Reversing out of the boundary cancels the
    // obsolete request; a short chapter cannot cascade into later chapters merely
    // because their first few pages happen to fit in the viewport.
    LaunchedEffect(listState, initialSession, retryToken, chapterSwitchInProgress) {
        if (chapterSwitchInProgress) return@LaunchedEffect
        snapshotFlow {
            val first = firstVisiblePage()
            val candidate = initialSession.chapters.getOrNull(nextChapterIndex)
            if (first != null && candidate != null && loadError.isBlank() &&
                shouldWarmNextChapter(
                    activeChapterIndex = first.session.chapterIndex,
                    nextChapterIndex = nextChapterIndex,
                    lastVisiblePageIndex = lastVisiblePageInChapter(first).pageIndex,
                    pageCount = first.session.pages.size,
                    nextChapterLocked = candidate.locked,
                )
            ) nextChapterIndex else null
        }.distinctUntilChanged().collectLatest { chapterIndex ->
            if (chapterIndex == null) return@collectLatest
            // Ignore transitory positions during a rapid reverse flick.
            delay(180)
            loading = true
            try {
                val chapter = initialSession.chapters[chapterIndex]
                val refs = withContext(Dispatchers.IO) {
                    val key = offlineStore.chapterKey(
                        initialSession.source.id,
                        initialSession.revision,
                        initialSession.bookKey,
                        chapter.url,
                    )
                    offlineStore.loadPageRefs(key)
                        ?: initialSession.engine.loadPages(initialSession.source, chapter)
                }
                val nextSession = initialSession.withChapter(chapterIndex, refs)
                // Appending references does not commit reading progress.
                pages.addAll(nextSession.pages.indices.map { MangaContinuousPage(nextSession, it) })
                nextChapterIndex = chapterIndex + 1
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                loadError = "下一章加载失败；检查网络或书源后重试"
            } finally {
                loading = false
            }
        }
    }

    // Once the next chapter has been resolved, warm only its first encoded page.
    // This uses the shared speculative permit and cache, never a decoded bitmap.
    // Moving away, entering the next chapter, switching mode or closing the reader
    // cancels this work; actual visible loading retains its independent retry path.
    LaunchedEffect(listState, initialSession, chapterSwitchInProgress) {
        if (chapterSwitchInProgress) return@LaunchedEffect
        snapshotFlow {
            val first = firstVisiblePage()
            val upcoming = pages.lastOrNull()?.session
            if (first != null && upcoming != null &&
                shouldWarmNextChapter(
                    activeChapterIndex = first.session.chapterIndex,
                    nextChapterIndex = upcoming.chapterIndex,
                    lastVisiblePageIndex = lastVisiblePageInChapter(first).pageIndex,
                    pageCount = first.session.pages.size,
                    nextChapterLocked = upcoming.chapter.locked,
                )
            ) upcoming else null
        }.distinctUntilChanged().collectLatest { upcoming ->
            if (upcoming != null) store.prefetchPage(upcoming, 0)
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().testTag("webtoon-continuous-list"),
        userScrollEnabled = zoom == 1f && !chapterSwitchInProgress,
    ) {
        items(
            items = pages,
            key = { item -> "${item.session.chapterKey}:${item.pageIndex}" },
        ) { item ->
            val pageNumber = item.session.pages[item.pageIndex].pageNumber + 1
            ReaderImage(
                store = store,
                session = item.session,
                index = item.pageIndex,
                vertical = true,
                zoom = if (item.session.chapterKey == activeChapterKey &&
                    item.pageIndex == activePage
                ) zoom else 1f,
                pan = if (item.session.chapterKey == activeChapterKey &&
                    item.pageIndex == activePage
                ) pan else Offset.Zero,
                transformEnabled = item.session.chapterKey == activeChapterKey &&
                    item.pageIndex == activePage,
                onTransform = onTransform,
                pageDescription = "${item.session.chapter.title} · 第 ${pageNumber} 页",
                requestPriority = if (listState.layoutInfo.visibleItemsInfo.any {
                    it.key == "${item.session.chapterKey}:${item.pageIndex}"
                }) {
                    ReaderImageRequestPriority.VISIBLE
                } else {
                    ReaderImageRequestPriority.PREFETCH
                },
            )
        }
        item(key = "webtoon-continuous-footer") {
            Column(
                Modifier.fillMaxWidth().padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                when {
                    loading -> {
                        CircularProgressIndicator()
                        Text("正在加载下一章")
                    }
                    loadError.isNotBlank() -> {
                        Text(loadError, color = MaterialTheme.colorScheme.error)
                        Button(onClick = {
                            loadError = ""
                            retryToken++
                        }) { Text("重试加载下一章") }
                    }
                    initialSession.chapters.getOrNull(nextChapterIndex)?.locked == true ->
                        Text("下一章受限，请手动选择章节")
                    nextChapterIndex < initialSession.chapters.size -> Text("继续下滑加载下一章")
                    else -> Text("已经读到最后一章")
                }
            }
        }
    }
}

@Composable
private fun MangaDoublePageSpread(
    store: MangaReaderStore,
    session: MangaReaderSession,
    spreadIndex: Int,
    mode: MangaReadingMode,
    zoom: Float,
    pan: Offset,
    transformEnabled: Boolean,
    requestPriority: ReaderImageRequestPriority,
    onTransform: (Float, Offset) -> Unit,
) {
    val pages = visualSpreadPageIndices(spreadIndex, session.pages.size, mode.isRightToLeft)
    var viewportSize by remember(session.chapterKey, spreadIndex, mode) {
        mutableStateOf(IntSize.Zero)
    }
    val transformState = rememberTransformableState { centroid, zoomChange, panChange, _ ->
        val viewport = Size(viewportSize.width.toFloat(), viewportSize.height.toFloat())
        val transform = updateReaderImageTransform(
            currentScale = zoom,
            currentTranslation = pan,
            centroid = centroid,
            zoomChange = zoomChange,
            panChange = panChange,
            viewport = viewport,
            source = viewport,
        )
        onTransform(transform.scale, transform.translation)
    }

    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { viewportSize = it }
            .graphicsLayer {
                scaleX = zoom
                scaleY = zoom
                translationX = pan.x
                translationY = pan.y
                clip = true
            }
            .pointerInput(transformEnabled, zoom, pan, viewportSize) {
                if (transformEnabled) {
                    detectDoubleTapWithoutConsuming { tapOffset ->
                        val viewport = Size(viewportSize.width.toFloat(), viewportSize.height.toFloat())
                        val transform = toggleReaderDoubleTapZoom(
                            currentScale = zoom,
                            currentTranslation = pan,
                            tapOffset = tapOffset,
                            viewport = viewport,
                            source = viewport,
                        )
                        onTransform(transform.scale, transform.translation)
                    }
                }
            }
            .transformable(
                state = transformState,
                canPan = { transformEnabled && zoom > 1f },
                enabled = transformEnabled,
            )
            .then(
                if (transformEnabled) {
                    Modifier
                        .testTag("manga-reader-spread")
                        .semantics { stateDescription = readerZoomStateDescription(zoom) }
                } else {
                    Modifier
                }
            ),
    ) {
        if (pages.size == 1) {
            // The cover always sits on the right; an unmatched final page follows reading direction.
            val placeOnRight = spreadIndex == 0 || mode.isRightToLeft
            Row(Modifier.fillMaxSize()) {
                if (placeOnRight) Spacer(Modifier.weight(1f))
                ReaderImage(
                    store, session, pages.single(), vertical = false, zoom = 1f,
                    modifier = Modifier.weight(1f),
                    requestPriority = requestPriority,
                )
                if (!placeOnRight) Spacer(Modifier.weight(1f))
            }
        } else {
            Row(Modifier.fillMaxSize()) {
                pages.forEach { page ->
                    ReaderImage(
                        store, session, page, vertical = false, zoom = 1f,
                        modifier = Modifier.weight(1f),
                        requestPriority = requestPriority,
                    )
                }
            }
        }
    }
}

private fun readerZoomStateDescription(scale: Float): String {
    val label = if (scale == scale.toInt().toFloat()) scale.toInt().toString() else scale.toString()
    return "缩放 ${label}×"
}

private data class TiledReaderPage(
    val bytes: ByteArray,
    val info: MangaImageInfo,
    val pageKey: String,
)

private data class ReaderImageLoadResult(
    val bitmap: ReaderBitmapLease? = null,
    val tiledPage: TiledReaderPage? = null,
)

@Composable
private fun ReaderImage(
    store: MangaReaderStore,
    session: MangaReaderSession,
    index: Int,
    vertical: Boolean,
    zoom: Float,
    modifier: Modifier = Modifier,
    pageDescription: String? = null,
    pan: Offset = Offset.Zero,
    transformEnabled: Boolean = false,
    onTransform: ((Float, Offset) -> Unit)? = null,
    requestPriority: ReaderImageRequestPriority = ReaderImageRequestPriority.VISIBLE,
) {
    var image by remember(session.chapterKey, index) { mutableStateOf<ReaderBitmapLease?>(null) }
    var tiledPage by remember(session.chapterKey, index) { mutableStateOf<TiledReaderPage?>(null) }
    var failed by remember(session.chapterKey, index) { mutableStateOf(false) }
    var failureMessage by remember(session.chapterKey, index) { mutableStateOf("") }
    var retry by remember(session.chapterKey, index) { mutableStateOf(0) }
    var viewportSize by remember(session.chapterKey, index) { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(session.chapterKey, index, retry, vertical, requestPriority) {
        failed = false
        failureMessage = ""
        image = null
        tiledPage = null
        try {
            val bytes = withContext(Dispatchers.IO) {
                store.imageBytesForReader(
                    session,
                    index,
                    refresh = retry > 0,
                    priority = requestPriority,
                )
            }
            if (requestPriority == ReaderImageRequestPriority.PREFETCH) {
                // Keep encoded bytes warm; allocate a native Bitmap only after the page enters the viewport.
                return@LaunchedEffect
            }
            val info = withContext(Dispatchers.IO) { MangaImageDecoder.inspect(bytes) }
            val loaded = if (vertical && info.requiresTiling) {
                ReaderImageLoadResult(
                    tiledPage = TiledReaderPage(bytes, info, session.cacheKey(index))
                )
            } else {
                val lease = decodeReaderBitmapForPriority(
                    priority = requestPriority,
                    expectedPixels = MangaImageDecoder.estimatedPeakDecodePixels(info),
                    retainedPixels = MangaImageDecoder.estimatedRetainedBitmapPixels(info),
                ) {
                    MangaImageDecoder.decode(bytes)
                }
                lease?.let { ReaderImageLoadResult(bitmap = it) }
            }
            if (loaded != null) {
                image = loaded.bitmap
                tiledPage = loaded.tiledPage
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: OfflineChapterImageUnavailableException) {
            if (requestPriority == ReaderImageRequestPriority.VISIBLE) {
                failed = true
                failureMessage = e.message
                    ?: "离线章节图片缺失或损坏，请返回离线管理重新下载该章节"
            }
        } catch (e: Exception) {
            if (requestPriority == ReaderImageRequestPriority.VISIBLE) {
                failed = true
                failureMessage = e.message?.takeIf { it.isNotBlank() }
                    ?: "第 ${session.pages[index].pageNumber + 1} 页加载失败"
            }
        }
    }

    // Each full-page bitmap is owned by this page composable. Tiled pages use a
    // separate lease per visible region and never allocate the complete tall image.
    val lease = image
    ReaderBitmapLeaseEffect(lease)
    val bitmap = lease?.imageBitmap
    val currentZoom by rememberUpdatedState(zoom)
    val currentPan by rememberUpdatedState(pan)
    val currentViewport by rememberUpdatedState(viewportSize)
    val currentOnTransform by rememberUpdatedState(onTransform)
    val pageLabel = pageDescription ?: "第 ${session.pages[index].pageNumber + 1} 页"
    val transformState = rememberTransformableState { centroid, zoomChange, panChange, _ ->
        val currentBitmap = bitmap
        val callback = onTransform
        if (transformEnabled && currentBitmap != null && callback != null) {
            val viewport = Size(viewportSize.width.toFloat(), viewportSize.height.toFloat())
            val transform = updateReaderImageTransform(
                currentScale = zoom,
                currentTranslation = pan,
                centroid = centroid,
                zoomChange = zoomChange,
                panChange = panChange,
                viewport = viewport,
                source = Size(currentBitmap.width.toFloat(), currentBitmap.height.toFloat()),
            )
            callback(transform.scale, transform.translation)
        }
    }

    when {
        vertical && tiledPage != null -> {
            TiledReaderImage(
                store = store,
                page = tiledPage!!,
                pageDescription = pageLabel,
                modifier = modifier,
            )
        }
        bitmap != null -> {
            if (vertical) {
                Image(
                    bitmap = bitmap,
                    contentDescription = pageLabel,
                    modifier = modifier
                        .fillMaxWidth()
                        .aspectRatio(bitmap.width.toFloat() / bitmap.height)
                        .onSizeChanged { viewportSize = it }
                        .graphicsLayer {
                            scaleX = if (transformEnabled) zoom else 1f
                            scaleY = if (transformEnabled) zoom else 1f
                            translationX = if (transformEnabled) pan.x else 0f
                            translationY = if (transformEnabled) pan.y else 0f
                            clip = true
                        }
                        .pointerInput(transformEnabled, zoom, pan, viewportSize, bitmap) {
                            val callback = onTransform
                            val currentBitmap = bitmap
                            if (transformEnabled && callback != null && currentBitmap != null) {
                                detectDoubleTapWithoutConsuming { tapOffset ->
                                    val transform = toggleReaderDoubleTapZoom(
                                        currentScale = zoom,
                                        currentTranslation = pan,
                                        tapOffset = tapOffset,
                                        viewport = Size(
                                            viewportSize.width.toFloat(),
                                            viewportSize.height.toFloat(),
                                        ),
                                        source = Size(
                                            currentBitmap.width.toFloat(),
                                            currentBitmap.height.toFloat(),
                                        ),
                                    )
                                    callback(transform.scale, transform.translation)
                                }
                            }
                        }
                        .pointerInput(transformEnabled, bitmap) {
                            if (transformEnabled && bitmap != null && currentOnTransform != null) {
                                detectReaderImageTransformGestures(
                                    currentScale = { currentZoom },
                                    currentTranslation = { currentPan },
                                    viewport = {
                                        Size(currentViewport.width.toFloat(), currentViewport.height.toFloat())
                                    },
                                    source = { Size(bitmap.width.toFloat(), bitmap.height.toFloat()) },
                                    onTransform = { nextZoom, nextPan ->
                                        currentOnTransform?.invoke(nextZoom, nextPan)
                                    },
                                )
                            }
                        }
                        .then(
                            if (transformEnabled) {
                                Modifier
                                    .testTag("manga-reader-vertical-image")
                                    .semantics { stateDescription = readerZoomStateDescription(zoom) }
                            } else {
                                Modifier
                            }
                        ),
                    contentScale = ContentScale.FillWidth,
                )
            } else {
                Box(
                    modifier
                        .fillMaxSize()
                        .onSizeChanged { viewportSize = it },
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = pageLabel,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = if (transformEnabled) zoom else 1f
                                scaleY = if (transformEnabled) zoom else 1f
                                translationX = if (transformEnabled) pan.x else 0f
                                translationY = if (transformEnabled) pan.y else 0f
                                clip = true
                            }
                            .pointerInput(transformEnabled, zoom, pan, viewportSize, bitmap) {
                                val callback = onTransform
                                val currentBitmap = bitmap
                                if (transformEnabled && callback != null && currentBitmap != null) {
                                    detectDoubleTapWithoutConsuming { tapOffset ->
                                        val transform = toggleReaderDoubleTapZoom(
                                            currentScale = zoom,
                                            currentTranslation = pan,
                                            tapOffset = tapOffset,
                                            viewport = Size(
                                                viewportSize.width.toFloat(),
                                                viewportSize.height.toFloat(),
                                            ),
                                            source = Size(
                                                currentBitmap.width.toFloat(),
                                                currentBitmap.height.toFloat(),
                                            ),
                                        )
                                        callback(transform.scale, transform.translation)
                                    }
                                }
                            }
                            .transformable(
                                state = transformState,
                                canPan = { transformEnabled && zoom > 1f },
                                enabled = transformEnabled,
                            )
                            .then(
                                if (transformEnabled) {
                                    Modifier
                                        .testTag("manga-reader-paged-image")
                                        .semantics { stateDescription = readerZoomStateDescription(zoom) }
                                } else {
                                    Modifier
                                }
                            ),
                        contentScale = ContentScale.Fit,
                    )
                }
            }
        }
        else -> {
            Box(if (vertical) modifier.fillMaxWidth().height(320.dp) else modifier.fillMaxSize(),
                contentAlignment = Alignment.Center) {
                if (failed) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(failureMessage.ifBlank { "第 ${session.pages[index].pageNumber + 1} 页加载失败" })
                    if (session.engine !== OfflineOnlyMangaSourceEngine) {
                        Button(onClick = { retry++ }) { Text("重试本页") }
                    }
                } else CircularProgressIndicator()
            }
        }
    }
}

@Composable
private fun TiledReaderImage(
    store: MangaReaderStore,
    page: TiledReaderPage,
    pageDescription: String,
    modifier: Modifier = Modifier,
) {
    val configuration = LocalConfiguration.current
    // Keep the tile list bounded inside the outer chapter list. Compose's nested-scroll
    // chain hands off further downward motion to the outer list at the final tile.
    val viewportHeight = (configuration.screenHeightDp - 220).coerceAtLeast(320).dp
    key(page.pageKey, page.info.geometryKey) {
        val restoredPosition = remember {
            store.restoreTileScrollPosition(page.pageKey, page.info.geometryKey, page.info.tileCount)
        }
        val state = rememberLazyListState(
            initialFirstVisibleItemIndex = restoredPosition.first,
            initialFirstVisibleItemScrollOffset = restoredPosition.second,
        )
        LaunchedEffect(state, page.pageKey, page.info.geometryKey) {
            snapshotFlow { state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset }
                .distinctUntilChanged()
                .collectLatest { (tileIndex, scrollOffset) ->
                    delay(250)
                    store.saveTileScrollPosition(
                        page.pageKey,
                        page.info.geometryKey,
                        tileIndex,
                        scrollOffset,
                        page.info.tileCount,
                    )
                }
        }
        DisposableEffect(state, page.pageKey, page.info.geometryKey) {
            onDispose {
                store.saveTileScrollPosition(
                    page.pageKey,
                    page.info.geometryKey,
                    state.firstVisibleItemIndex,
                    state.firstVisibleItemScrollOffset,
                    page.info.tileCount,
                )
            }
        }
        LazyColumn(
            state = state,
            modifier = modifier.fillMaxWidth().height(viewportHeight).testTag("webtoon-tile-list"),
        ) {
            items(
                count = page.info.tileCount,
                key = { index -> "$pageDescription:tile:$index" },
            ) { tileIndex ->
                ReaderImageTile(
                    bytes = page.bytes,
                    info = page.info,
                    tileIndex = tileIndex,
                    pageDescription = pageDescription,
                    requestPriority = if (state.layoutInfo.visibleItemsInfo.any { it.index == tileIndex }) {
                        ReaderImageRequestPriority.VISIBLE
                    } else {
                        ReaderImageRequestPriority.PREFETCH
                    },
                )
            }
        }
    }
}

@Composable
private fun ReaderImageTile(
    bytes: ByteArray,
    info: MangaImageInfo,
    tileIndex: Int,
    pageDescription: String,
    requestPriority: ReaderImageRequestPriority,
) {
    var lease by remember(bytes, tileIndex) { mutableStateOf<ReaderBitmapLease?>(null) }
    var failed by remember(bytes, tileIndex) { mutableStateOf(false) }
    var retry by remember(bytes, tileIndex) { mutableIntStateOf(0) }
    val expectedHeight = info.sourceHeightForTile(tileIndex)
    val expectedAspectRatio = info.sourceWidth.toFloat() / expectedHeight.toFloat()

    LaunchedEffect(bytes, tileIndex, retry, requestPriority) {
        lease = null
        failed = false
        try {
            val tilePixels = info.decodedWidth.toLong() * info.decodedHeightForTile(tileIndex)
            lease = decodeReaderBitmapForPriority(
                priority = requestPriority,
                expectedPixels = tilePixels,
            ) {
                MangaImageDecoder.decodeRegion(bytes, info, tileIndex)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = requestPriority == ReaderImageRequestPriority.VISIBLE
        }
    }

    val currentLease = lease
    ReaderBitmapLeaseEffect(currentLease)
    val bitmap = currentLease?.imageBitmap
    val description = "$pageDescription · 图块 ${tileIndex + 1}/${info.tileCount}"

    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = description,
            modifier = Modifier.fillMaxWidth().aspectRatio(bitmap.width.toFloat() / bitmap.height),
            contentScale = ContentScale.FillWidth,
        )
    } else {
        Box(
            modifier = Modifier.fillMaxWidth().aspectRatio(expectedAspectRatio),
            contentAlignment = Alignment.Center,
        ) {
            if (failed) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("图块加载失败")
                    TextButton(onClick = { retry++ }) { Text("重试图块") }
                }
            } else {
                CircularProgressIndicator()
            }
        }
    }
}
