package io.github.hgwdwi.tsubakireader.next.reader

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.NavigateNext
import androidx.compose.material.icons.filled.NavigateBefore
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.List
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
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
fun MangaReaderScreen(initialSession: MangaReaderSession, onClose: () -> Unit,
    initialPage: Int? = null, onProgress: (MangaReaderSession, Int) -> Unit = { _, _ -> }) {
    val context = LocalContext.current
    val store = remember(context.applicationContext) { MangaReaderStore(context) }
    val offlineStore = remember(context.applicationContext) { MangaOfflineChapterStore(context) }
    var session by remember(initialSession) { mutableStateOf(initialSession) }
    var mode by remember { mutableStateOf(store.mode()) }
    var position by remember(session.chapterKey) { mutableStateOf(
        if (session.chapterKey == initialSession.chapterKey && initialPage != null) restorePage(initialPage, session.pages.size)
        else store.restore(session)) }
    var continuousSession by remember(session.chapterKey) { mutableStateOf(session) }
    var continuousPosition by remember(session.chapterKey) { mutableStateOf(position) }
    val toolbarSession = if (mode == MangaReadingMode.WEBTOON) continuousSession else session
    val toolbarPosition = if (mode == MangaReadingMode.WEBTOON) continuousPosition else position
    var jump by remember(session.chapterKey) { mutableStateOf<Int?>(null) }
    var jumpChapterKey by remember(session.chapterKey) { mutableStateOf(session.chapterKey) }
    var jumpDialog by remember { mutableStateOf(false) }
    var jumpText by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var zoom by remember(session.chapterKey, mode) { mutableStateOf(1f) }
    var controlsVisible by remember { mutableStateOf(true) }
    var settingsVisible by remember { mutableStateOf(false) }
    var chapterPickerVisible by remember { mutableStateOf(false) }
    var sideTapEnabled by remember { mutableStateOf(store.sideTapEnabled()) }
    var showQuickModes by remember { mutableStateOf(store.showQuickModes()) }
    var readerBackground by remember { mutableStateOf(store.readerBackground()) }
    var imageFit by remember { mutableStateOf(store.readerImageFit()) }
    var customBrightness by remember { mutableStateOf(store.customBrightnessEnabled()) }
    var brightness by remember { mutableStateOf(store.readerBrightness()) }
    val canvasColor = when (readerBackground) {
        MangaReaderBackground.BLACK -> Color.Black
        MangaReaderBackground.GRAY -> Color(0xFF303030)
        MangaReaderBackground.WHITE -> Color.White
    }
    val canvasContentColor = if (readerBackground == MangaReaderBackground.WHITE) Color.Black else Color.White
    val scope = rememberCoroutineScope()
    BackHandler {
        if (chapterPickerVisible) chapterPickerVisible = false
        else if (settingsVisible) settingsVisible = false
        else if (!busy) onClose()
    }
    ReaderImmersiveSystemBars(immersive = !controlsVisible)
    ReaderWindowBrightness(customBrightness, brightness)

    fun setPosition(index: Int) {
        val requested = restorePage(index, session.pages.size)
        val next = if (mode.isDoublePage) {
            firstPageIndexForSpread(spreadIndexForPage(requested, session.pages.size), session.pages.size)
        } else requested
        if (position != next) { position = next; zoom = 1f }
        store.save(session, next)
        continuousSession = session
        continuousPosition = next
        onProgress(session, chapterProgressPage(next, session.pages.size, mode.isDoublePage))
    }

    fun changeReadingMode(option: MangaReadingMode) {
        if (busy || option == mode) return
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
    }

    fun requestJump(target: Int) {
        jumpChapterKey = toolbarSession.chapterKey
        jump = target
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
        requestJump(target)
    }

    val readerPageCount = if (mode.isDoublePage) spreadCount(toolbarSession.pages.size) else toolbarSession.pages.size
    val readerPageIndex = if (mode.isDoublePage) spreadIndexForPage(toolbarPosition, toolbarSession.pages.size) else toolbarPosition
    val isPagedMode = mode != MangaReadingMode.VERTICAL && mode != MangaReadingMode.WEBTOON
    var sliderPreview by remember(toolbarSession.chapterKey, mode) { mutableStateOf<Float?>(null) }
    val previewLogicalPage = sliderPreview?.let {
        logicalPageForSliderIndex(it.roundToInt(), toolbarSession.pages.size, mode.isDoublePage)
    }
    fun finishSliderJump() {
        val target = sliderPreview?.let {
            logicalPageForSliderIndex(it.roundToInt(), toolbarSession.pages.size, mode.isDoublePage)
        }
        sliderPreview = null
        if (!busy && target != null) requestJump(target)
    }

    val handleReaderTap by rememberUpdatedState<(Float, Float) -> Unit>({ x, y ->
        when (readerTapAction(x, y, mode, controlsVisible, zoom, busy)) {
            ReaderTapAction.TOGGLE_CONTROLS -> controlsVisible = !controlsVisible
            ReaderTapAction.PREVIOUS -> if (sideTapEnabled && readerPageIndex > 0) movePage(-1)
            ReaderTapAction.NEXT -> if (sideTapEnabled && readerPageIndex < readerPageCount - 1) movePage(1)
            ReaderTapAction.NONE -> Unit
        }
    })

    fun switchChapter(index: Int) {
        if (busy || index !in session.chapters.indices || session.chapters[index].locked) return
        if (index == toolbarSession.chapterIndex) return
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
                session = nextSession
                continuousSession = nextSession
                continuousPosition = store.restore(nextSession)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "章节加载失败，保留当前章节；可以重试" }
            finally { busy = false }
        }
    }

    LaunchedEffect(busy, controlsVisible) {
        if (busy || !controlsVisible) sliderPreview = null
    }

    LaunchedEffect(session.chapterKey, position, mode) {
        // In spread mode both pages in the current spread are visible; prefetch the next spread.
        kotlinx.coroutines.delay(350)
        if (mode != MangaReadingMode.WEBTOON) {
            store.prefetch(session, if (mode.isDoublePage && position > 0) position + 1 else position)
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
                    requestJump((jumpText.toIntOrNull() ?: 1) - 1)
                    zoom = 1f
                    jumpDialog = false
                }) { Text("跳转") }
            },
            dismissButton = { TextButton(onClick = { jumpDialog = false }) { Text("取消") } }
        )
    }

    if (chapterPickerVisible) {
        val chapterListSession = toolbarSession
        var query by remember { mutableStateOf("") }
        var offlineKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
        LaunchedEffect(chapterListSession.bookKey, chapterListSession.revision) {
            try {
                offlineKeys = offlineStore.snapshot().chapters
                    .filter { it.sourceId == chapterListSession.source.id &&
                        it.bookKey == chapterListSession.bookKey &&
                        it.sourceRevision == chapterListSession.revision }
                    .map { it.chapterKey }.toSet()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { offlineKeys = emptySet() }
        }
        val matching = remember(chapterListSession.chapters, query) {
            chapterListSession.chapters.indices.filter { index ->
                query.isBlank() || chapterListSession.chapters[index].title.contains(query.trim(), ignoreCase = true)
                    || (index + 1).toString() == query.trim()
            }
        }
        val listState = rememberLazyListState(
            initialFirstVisibleItemIndex = chapterListSession.chapterIndex
        )
        LaunchedEffect(query) {
            val target = matching.indexOf(chapterListSession.chapterIndex).coerceAtLeast(0)
            if (matching.isNotEmpty()) listState.scrollToItem(if (query.isBlank()) target else 0)
        }
        ModalBottomSheet(
            onDismissRequest = { chapterPickerVisible = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                .navigationBarsPadding().testTag("manga-reader-chapter-sheet")) {
                Text("章节目录", style = MaterialTheme.typography.titleLarge)
                Text("当前：${chapterListSession.chapter.title}", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it.take(120) },
                    label = { Text("搜索章节") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("reader-chapter-query"),
                )
                Text("共 ${matching.size} / ${chapterListSession.chapters.size} 章",
                    style = MaterialTheme.typography.bodySmall)
                if (matching.isEmpty()) {
                    Text("没有匹配章节", modifier = Modifier.padding(vertical = 24.dp))
                } else {
                    LazyColumn(state = listState, modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp)
                        .testTag("reader-chapter-list")) {
                        items(matching, key = { it }) { index ->
                            val chapter = chapterListSession.chapters[index]
                            val isCurrent = index == chapterListSession.chapterIndex
                            val offlineKey = offlineStore.chapterKey(chapterListSession.source.id,
                                chapterListSession.revision, chapterListSession.bookKey, chapter.url)
                            val isLocal = offlineKey in offlineKeys
                            val available = !chapter.locked && (isLocal ||
                                chapterListSession.engine !== OfflineOnlyMangaSourceEngine)
                            TextButton(
                                onClick = {
                                    chapterPickerVisible = false
                                    if (!isCurrent) switchChapter(index)
                                },
                                enabled = !busy && (isCurrent || available),
                                modifier = Modifier.fillMaxWidth().testTag("reader-chapter-option-$index"),
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(chapter.title, maxLines = 2)
                                    Text(
                                        listOfNotNull(
                                            "第 ${index + 1} 项",
                                            "当前章节".takeIf { isCurrent },
                                            "已下载".takeIf { isLocal },
                                            "锁定".takeIf { chapter.locked },
                                            "离线不可用".takeIf { !available && !chapter.locked },
                                        ).joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                if (isCurrent) RadioButton(selected = true, onClick = null)
                            }
                            HorizontalDivider()
                        }
                    }
                }
                TextButton(onClick = { chapterPickerVisible = false }, modifier = Modifier.align(Alignment.End)) {
                    Text("关闭目录")
                }
            }
        }
    }

    if (settingsVisible) {
        ModalBottomSheet(
            onDismissRequest = { settingsVisible = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp)
                    .navigationBarsPadding().testTag("manga-reader-settings-sheet"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("阅读设置", style = MaterialTheme.typography.titleLarge)
                Text("阅读模式", style = MaterialTheme.typography.titleMedium)
                MangaReadingMode.entries.forEach { option ->
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = mode == option,
                            onClick = { changeReadingMode(option) },
                            enabled = !busy,
                        )
                        TextButton(onClick = { changeReadingMode(option) }, enabled = !busy) {
                            Text("模式 · ${option.label}")
                        }
                    }
                }
                HorizontalDivider()
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("侧边点击翻页")
                        Text("仅在沉浸式横向阅读时生效", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(
                        checked = sideTapEnabled,
                        onCheckedChange = { sideTapEnabled = it; store.saveSideTapEnabled(it) },
                        modifier = Modifier.testTag("reader-side-tap-switch"),
                    )
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("显示快捷模式栏")
                        Text("关闭后仍可在本面板切换阅读模式", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(
                        checked = showQuickModes,
                        onCheckedChange = { showQuickModes = it; store.saveShowQuickModes(it) },
                        modifier = Modifier.testTag("reader-quick-modes-switch"),
                    )
                }
                HorizontalDivider()
                Text("阅读外观", style = MaterialTheme.typography.titleMedium)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MangaReaderBackground.entries.forEach { option ->
                        FilterChip(
                            selected = readerBackground == option,
                            onClick = { readerBackground = option; store.saveReaderBackground(option) },
                            label = { Text(option.label) },
                            modifier = Modifier.testTag("reader-background-${option.name.lowercase()}"),
                        )
                    }
                }
                Text("横向图片显示", style = MaterialTheme.typography.titleMedium)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MangaReaderImageFit.entries.forEach { option ->
                        FilterChip(
                            selected = imageFit == option,
                            onClick = { imageFit = option; store.saveReaderImageFit(option); zoom = 1f },
                            label = { Text(option.label) },
                            modifier = Modifier.testTag("reader-image-fit-${option.name.lowercase()}"),
                        )
                    }
                }
                Text("适宽时可上下拖动；纵向条漫始终适宽", style = MaterialTheme.typography.bodySmall)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("独立阅读亮度")
                        Text("关闭时跟随系统；退出阅读自动恢复", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(
                        checked = customBrightness,
                        onCheckedChange = { customBrightness = it; store.saveCustomBrightnessEnabled(it) },
                        modifier = Modifier.testTag("reader-custom-brightness-switch"),
                    )
                }
                Text("亮度 ${(brightness * 100).roundToInt()}%")
                Slider(
                    value = brightness,
                    onValueChange = { brightness = normalizeReaderBrightness(it) },
                    onValueChangeFinished = { store.saveReaderBrightness(brightness) },
                    enabled = customBrightness,
                    valueRange = 0.05f..1f,
                    modifier = Modifier.testTag("reader-brightness-slider"),
                )
                TextButton(onClick = { settingsVisible = false }, modifier = Modifier.align(Alignment.End)) {
                    Text("完成")
                }
            }
        }
    }

    Scaffold(
        containerColor = canvasColor,
        contentColor = canvasContentColor,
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
                        IconButton(onClick = { chapterPickerVisible = true }, enabled = !busy) {
                            Icon(Icons.Filled.List, contentDescription = "章节目录")
                        }
                        IconButton(onClick = { settingsVisible = true }, enabled = !busy) {
                            Icon(Icons.Filled.Settings, contentDescription = "阅读设置")
                        }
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
                                enabled = !busy && toolbarSession.chapterIndex > 0 &&
                                    !toolbarSession.chapters[toolbarSession.chapterIndex - 1].locked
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
                                    pageCounterLabel(previewLogicalPage ?: toolbarPosition, toolbarSession.pages.size, mode.isDoublePage),
                                    color = Color.White
                                )
                            }
                            TextButton(
                                onClick = { switchChapter(toolbarSession.chapterIndex + 1) },
                                enabled = !busy && toolbarSession.chapterIndex < toolbarSession.chapters.lastIndex &&
                                    !toolbarSession.chapters[toolbarSession.chapterIndex + 1].locked
                            ) {
                                Text("后一列表章", color = Color.White)
                                Icon(Icons.Filled.NavigateNext, contentDescription = null, tint = Color.White)
                            }
                        }
                        if (!showQuickModes && isPagedMode) {
                            Row(
                                Modifier.fillMaxWidth().testTag("reader-compact-navigation"),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                IconButton(onClick = { movePage(-1); zoom = 1f },
                                    enabled = readerPageIndex > 0 && !busy) {
                                    Icon(
                                        if (mode.isRightToLeft) Icons.Filled.NavigateNext else Icons.Filled.NavigateBefore,
                                        contentDescription = "上一页",
                                    )
                                }
                                Slider(
                                    value = sliderPreview ?: readerPageIndex.toFloat(),
                                    onValueChange = { sliderPreview = it },
                                    onValueChangeFinished = { finishSliderJump() },
                                    valueRange = 0f..(readerPageCount - 1).coerceAtLeast(1).toFloat(),
                                    enabled = !busy && readerPageCount > 1,
                                    modifier = Modifier.weight(1f).testTag("manga-reader-page-slider"),
                                )
                                IconButton(onClick = { movePage(1); zoom = 1f },
                                    enabled = readerPageIndex < readerPageCount - 1 && !busy) {
                                    Icon(
                                        if (mode.isRightToLeft) Icons.Filled.NavigateBefore else Icons.Filled.NavigateNext,
                                        contentDescription = "下一页",
                                    )
                                }
                                TextButton(onClick = { zoom = if (zoom >= 3f) 1f else zoom + 1f },
                                    enabled = !busy, contentPadding = PaddingValues(horizontal = 4.dp)) {
                                    Text("${zoom.toInt()}×", color = Color.White)
                                }
                            }
                        } else {
                            Slider(
                                value = sliderPreview ?: readerPageIndex.toFloat(),
                                onValueChange = { sliderPreview = it },
                                onValueChangeFinished = { finishSliderJump() },
                                valueRange = 0f..(readerPageCount - 1).coerceAtLeast(1).toFloat(),
                                enabled = !busy && readerPageCount > 1,
                                modifier = Modifier.fillMaxWidth().height(40.dp)
                                    .testTag("manga-reader-page-slider"),
                            )
                        }
                        if (showQuickModes) Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                                .testTag("reader-quick-mode-row"),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            MangaReadingMode.entries.forEach { option ->
                                FilterChip(
                                    selected = mode == option,
                                    onClick = { changeReadingMode(option) },
                                    enabled = !busy,
                                    label = { Text(option.label, maxLines = 1) }
                                )
                            }
                        }
                        if (showQuickModes && isPagedMode) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(
                                    onClick = { movePage(-1); zoom = 1f },
                                    enabled = readerPageIndex > 0 && !busy
                                ) { Text("上一页", color = Color.White) }
                                TextButton(
                                    onClick = { zoom = if (zoom >= 3f) 1f else zoom + 1f }
                                ) {
                                    Icon(Icons.Filled.ZoomIn, contentDescription = null, tint = Color.White)
                                    Text("缩放 ${zoom.toInt()}×", color = Color.White)
                                }
                                TextButton(
                                    onClick = { movePage(1); zoom = 1f },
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
            Modifier.fillMaxSize().padding(padding).background(canvasColor)
                .testTag("manga-reader-content")
                .pointerInput(Unit) {
                    // Observe only unconsumed taps after child gestures. Scrolling,
                    // zoom panning and retry buttons retain their own input handling.
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = true, pass = PointerEventPass.Final)
                        val up = waitForUpOrCancellation(pass = PointerEventPass.Final)
                        if (up != null && size.width > 0 && size.height > 0 &&
                            (up.position - down.position).getDistance() <= viewConfiguration.touchSlop
                        ) {
                            handleReaderTap(down.position.x / size.width, down.position.y / size.height)
                        }
                    }
                }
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
                    LazyColumn(state = list, modifier = Modifier.fillMaxSize(), userScrollEnabled = !busy) {
                        items(session.pages.size, key = { session.pages[it].pageNumber }) { index ->
                            ReaderImage(store, session, index, vertical = true, zoom = 1f)
                        }
                    }
                } else if (mode == MangaReadingMode.WEBTOON) {
                    MangaContinuousReader(
                        store = store,
                        offlineStore = offlineStore,
                        initialSession = session,
                        initialPage = position,
                        jumpChapterKey = jumpChapterKey,
                        jumpPage = jump,
                        onJumpHandled = { jump = null },
                        onActivePage = { active, page ->
                            continuousSession = active
                            continuousPosition = page
                            onProgress(active, page)
                        },
                    )
                } else {
                    val pager = rememberPagerState(initialPage = readerPageIndex) { readerPageCount }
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
                            MangaDoublePageSpread(store, session, index, mode, zoom, imageFit)
                        } else {
                            ReaderImage(store, session, index, vertical = false, zoom = if (index == position) zoom else 1f, imageFit = imageFit)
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
                    Text("显示工具栏", color = canvasContentColor)
                }
            }
        }
    }
}

/** Scope brightness to the host window and restore its original value on disposal. */
@Composable
private fun ReaderWindowBrightness(enabled: Boolean, brightness: Float) {
    val view = LocalView.current
    val window = remember(view.context) { view.context.readerActivity()?.window }
    DisposableEffect(window, enabled) {
        if (window == null || !enabled) {
            onDispose { }
        } else {
            val original = window.attributes.screenBrightness
            onDispose {
                window.attributes = window.attributes.apply { screenBrightness = original }
            }
        }
    }
    SideEffect {
        if (enabled && window != null) {
            val value = normalizeReaderBrightness(brightness)
            if (window.attributes.screenBrightness != value) {
                window.attributes = window.attributes.apply { screenBrightness = value }
            }
        }
    }
}

/** Hide system bars only while this reader is immersive; restore the host's prior policy on exit. */
@Composable
private fun ReaderImmersiveSystemBars(immersive: Boolean) {
    val view = LocalView.current
    val activity = remember(view.context) { view.context.readerActivity() }
    val window = activity?.window
    DisposableEffect(window, view, immersive) {
        if (window == null || !immersive) {
            onDispose { }
        } else {
            val controller = WindowCompat.getInsetsController(window, view)
            val previousBehavior = controller.systemBarsBehavior
            val insets = ViewCompat.getRootWindowInsets(view)
            val statusWasVisible = insets?.isVisible(WindowInsetsCompat.Type.statusBars()) ?: true
            val navigationWasVisible = insets?.isVisible(WindowInsetsCompat.Type.navigationBars()) ?: true
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
            onDispose {
                controller.systemBarsBehavior = previousBehavior
                if (statusWasVisible) controller.show(WindowInsetsCompat.Type.statusBars())
                else controller.hide(WindowInsetsCompat.Type.statusBars())
                if (navigationWasVisible) controller.show(WindowInsetsCompat.Type.navigationBars())
                else controller.hide(WindowInsetsCompat.Type.navigationBars())
            }
        }
    }
}

private tailrec fun Context.readerActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> if (baseContext === this) null else baseContext.readerActivity()
    else -> null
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
    jumpChapterKey: String,
    jumpPage: Int?,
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

    val currentOnActivePage by rememberUpdatedState(onActivePage)

    // Persist visible-page progress independently of potentially slow image fetches.
    LaunchedEffect(listState, initialSession) {
        snapshotFlow { pages.getOrNull(listState.firstVisibleItemIndex) }
            .distinctUntilChanged()
            .collect { item ->
                if (item != null) {
                    store.save(item.session, item.pageIndex)
                    currentOnActivePage(item.session, item.pageIndex)
                }
            }
    }

    // Cancel obsolete prefetch work as the reader moves, without delaying progress.
    LaunchedEffect(listState, initialSession) {
        snapshotFlow { pages.getOrNull(listState.firstVisibleItemIndex) }
            .distinctUntilChanged()
            .collectLatest { item ->
                if (item != null) store.prefetch(item.session, item.pageIndex)
            }
    }

    // A jump belongs to the chapter selected when the request was issued.
    // Appending pages or changing the visible chapter must not retarget it.
    LaunchedEffect(jumpPage, jumpChapterKey) {
        val target = jumpPage ?: return@LaunchedEffect
        val globalIndex = pages.indexOfFirst {
            it.session.chapterKey == jumpChapterKey && it.pageIndex == target
        }
        if (globalIndex >= 0) listState.scrollToItem(globalIndex)
        onJumpHandled()
    }

    LaunchedEffect(listState, pages.size, nextChapterIndex, retryToken) {
        snapshotFlow {
            val lastVisiblePage = listState.layoutInfo.visibleItemsInfo
                .lastOrNull { it.index < pages.size }?.index
                ?: listState.firstVisibleItemIndex
            Triple(lastVisiblePage, pages.size, loading)
        }.distinctUntilChanged().collect { (lastVisiblePage, _, isLoading) ->
            val visiblePage = pages.getOrNull(lastVisiblePage)
            val approachingEndOfLoadedChapter = visiblePage != null &&
                visiblePage.session.chapterIndex == nextChapterIndex - 1 &&
                visiblePage.pageIndex >= visiblePage.session.pages.lastIndex - 1
            if (!isLoading && loadError.isBlank() &&
                nextChapterIndex < initialSession.chapters.size &&
                approachingEndOfLoadedChapter
            ) {
                loading = true
                loadError = ""
                val chapterIndex = nextChapterIndex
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
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().testTag("webtoon-continuous-list"),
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
                zoom = 1f,
                pageDescription = "${item.session.chapter.title} · 第 ${pageNumber} 页",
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
    imageFit: MangaReaderImageFit,
) {
    val pages = visualSpreadPageIndices(spreadIndex, session.pages.size, mode.isRightToLeft)
    if (pages.size == 1) {
        // The cover always sits on the right; an unmatched final page follows reading direction.
        val placeOnRight = spreadIndex == 0 || mode.isRightToLeft
        Row(Modifier.fillMaxSize()) {
            if (placeOnRight) Spacer(Modifier.weight(1f))
            ReaderImage(store, session, pages.single(), vertical = false, zoom = zoom, modifier = Modifier.weight(1f), imageFit = imageFit)
            if (!placeOnRight) Spacer(Modifier.weight(1f))
        }
    } else {
        Row(Modifier.fillMaxSize()) {
            pages.forEach { page ->
                ReaderImage(store, session, page, vertical = false, zoom = zoom, modifier = Modifier.weight(1f), imageFit = imageFit)
            }
        }
    }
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
    imageFit: MangaReaderImageFit = MangaReaderImageFit.SCREEN,
) {
    var image by remember(session.chapterKey, index) { mutableStateOf<ReaderBitmapLease?>(null) }
    var tiledPage by remember(session.chapterKey, index) { mutableStateOf<TiledReaderPage?>(null) }
    var failed by remember(session.chapterKey, index) { mutableStateOf(false) }
    var failureMessage by remember(session.chapterKey, index) { mutableStateOf("") }
    var retry by remember(session.chapterKey, index) { mutableStateOf(0) }
    var pan by remember(session.chapterKey, index, zoom, imageFit) { mutableStateOf(Offset.Zero) }

    LaunchedEffect(session.chapterKey, index, retry, vertical) {
        failed = false
        failureMessage = ""
        image = null
        tiledPage = null
        try {
            val bytes = withContext(Dispatchers.IO) {
                store.imageBytes(session, index, refresh = retry > 0)
            }
            val info = withContext(Dispatchers.IO) { MangaImageDecoder.inspect(bytes) }
            val loaded = if (vertical && info.requiresTiling) {
                ReaderImageLoadResult(
                    tiledPage = TiledReaderPage(bytes, info, session.cacheKey(index))
                )
            } else {
                val lease = decodeReaderBitmap {
                    MangaImageDecoder.decode(bytes)
                }
                ReaderImageLoadResult(bitmap = lease)
            }
            image = loaded.bitmap
            tiledPage = loaded.tiledPage
        } catch (e: CancellationException) {
            throw e
        } catch (e: OfflineChapterImageUnavailableException) {
            failed = true
            failureMessage = e.message
                ?: "离线章节图片缺失或损坏，请返回离线管理重新下载该章节"
        } catch (e: Exception) {
            failed = true
            failureMessage = e.message?.takeIf { it.isNotBlank() }
                ?: "第 ${session.pages[index].pageNumber + 1} 页加载失败"
        }
    }

    // Each full-page bitmap is owned by this page composable. Tiled pages use a
    // separate lease per visible region and never allocate the complete tall image.
    val lease = image
    ReaderBitmapLeaseEffect(lease)
    val bitmap = lease?.imageBitmap
    val pageLabel = pageDescription ?: "第 ${session.pages[index].pageNumber + 1} 页"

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
                Image(bitmap, contentDescription = pageLabel,
                    modifier = modifier.fillMaxWidth().aspectRatio(bitmap.width.toFloat() / bitmap.height),
                    contentScale = ContentScale.FillWidth)
            } else {
                // Draw the full scaled bitmap into a clipped viewport without allocating
                // a giant intermediate bitmap or forcing an oversized Compose layout.
                fun boundedPan(delta: Offset, w: Float, h: Float): Offset {
                    val scale = readerImageScale(imageFit, bitmap.width, bitmap.height, w, h) * zoom
                    val maxX = ((bitmap.width * scale - w) / 2f).coerceAtLeast(0f)
                    val maxY = ((bitmap.height * scale - h) / 2f).coerceAtLeast(0f)
                    return Offset((pan.x + delta.x).coerceIn(-maxX, maxX),
                        (pan.y + delta.y).coerceIn(-maxY, maxY))
                }
                Canvas(
                    modifier = modifier.fillMaxSize().clipToBounds()
                        .semantics { contentDescription = pageLabel }
                        .pointerInput(zoom, imageFit, bitmap.width, bitmap.height) {
                            if (zoom > 1f) {
                                detectDragGestures { change, delta ->
                                    change.consume()
                                    pan = boundedPan(delta, size.width.toFloat(), size.height.toFloat())
                                }
                            } else if (imageFit == MangaReaderImageFit.WIDTH &&
                                bitmap.height.toFloat() * size.width / bitmap.width > size.height
                            ) {
                                detectVerticalDragGestures { change, delta ->
                                    change.consume()
                                    pan = boundedPan(Offset(0f, delta), size.width.toFloat(), size.height.toFloat())
                                }
                            }
                        }
                ) {
                    val scale = readerImageScale(imageFit, bitmap.width, bitmap.height,
                        size.width, size.height) * zoom
                    val width = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
                    val height = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
                    val offset = boundedPan(Offset.Zero, size.width, size.height)
                    drawImage(
                        image = bitmap,
                        dstOffset = IntOffset(((size.width - width) / 2f + offset.x).roundToInt(),
                            ((size.height - height) / 2f + offset.y).roundToInt()),
                        dstSize = IntSize(width, height),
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
) {
    var lease by remember(bytes, tileIndex) { mutableStateOf<ReaderBitmapLease?>(null) }
    var failed by remember(bytes, tileIndex) { mutableStateOf(false) }
    var retry by remember(bytes, tileIndex) { mutableIntStateOf(0) }
    val expectedHeight = info.sourceHeightForTile(tileIndex)
    val expectedAspectRatio = info.sourceWidth.toFloat() / expectedHeight.toFloat()

    LaunchedEffect(bytes, tileIndex, retry) {
        lease = null
        failed = false
        try {
            lease = decodeReaderBitmap {
                MangaImageDecoder.decodeRegion(bytes, info, tileIndex)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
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
