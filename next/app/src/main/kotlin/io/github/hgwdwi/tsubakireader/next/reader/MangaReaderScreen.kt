package io.github.hgwdwi.tsubakireader.next.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MangaReaderScreen(initialSession: MangaReaderSession, onClose: () -> Unit,
    initialPage: Int? = null, onProgress: (MangaReaderSession, Int) -> Unit = { _, _ -> }) {
    val context = LocalContext.current
    val store = remember(context.applicationContext) { MangaReaderStore(context) }
    var session by remember(initialSession) { mutableStateOf(initialSession) }
    var mode by remember { mutableStateOf(store.mode()) }
    var position by remember(session.chapterKey) { mutableStateOf(
        if (session.chapterKey == initialSession.chapterKey && initialPage != null) restorePage(initialPage, session.pages.size)
        else store.restore(session)) }
    var jump by remember(session.chapterKey) { mutableStateOf<Int?>(null) }
    var jumpDialog by remember { mutableStateOf(false) }
    var jumpText by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var zoom by remember(session.chapterKey, mode) { mutableStateOf(1f) }
    val scope = rememberCoroutineScope()
    BackHandler { if (!busy) onClose() }

    fun setPosition(index: Int) {
        val next = restorePage(index, session.pages.size)
        if (position != next) { position = next; zoom = 1f }
        store.save(session, next)
        onProgress(session, next)
    }

    fun switchChapter(index: Int) {
        if (busy || index !in session.chapters.indices) return
        busy = true
        error = ""
        val previous = session
        scope.launch {
            try {
                val refs = withContext(Dispatchers.IO) {
                    previous.engine.loadPages(previous.source, previous.chapters[index])
                }
                session = previous.withChapter(index, refs)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "章节加载失败，保留当前章节；可以重试" }
            finally { busy = false }
        }
    }

    LaunchedEffect(session.chapterKey, position) {
        // Visible-page composition starts first; prefetch remains cancellable when scrolling.
        kotlinx.coroutines.delay(350)
        store.prefetch(session, position)
    }

    if (jumpDialog) {
        AlertDialog(
            onDismissRequest = { jumpDialog = false },
            title = { Text("跳转页码（1–${session.pages.size}）") },
            text = { TextField(value = jumpText, onValueChange = { jumpText = it.take(5).filter(Char::isDigit) },
                singleLine = true, label = { Text("页码") }) },
            confirmButton = {
                TextButton(enabled = (jumpText.toIntOrNull()?.let { it in 1..session.pages.size } == true), onClick = {
                    jump = (jumpText.toIntOrNull() ?: 1) - 1
                    zoom = 1f
                    jumpDialog = false
                }) { Text("跳转") }
            },
            dismissButton = { TextButton(onClick = { jumpDialog = false }) { Text("取消") } }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(title = {
                Column {
                    Text(session.bookTitle, maxLines = 1)
                    Text(session.chapter.title, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }, navigationIcon = { TextButton(onClick = onClose, enabled = !busy) { Text("返回") } })
        },
        bottomBar = {
            Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { switchChapter(session.chapterIndex - 1) }, enabled = !busy && session.chapterIndex > 0) { Text("前一列表章") }
                    TextButton(onClick = { jumpText = (position + 1).toString(); jumpDialog = true }, enabled = !busy) { Text("${position + 1} / ${session.pages.size}") }
                    TextButton(onClick = { switchChapter(session.chapterIndex + 1) }, enabled = !busy && session.chapterIndex < session.chapters.lastIndex) { Text("后一列表章") }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    MangaReadingMode.entries.forEach { option ->
                        TextButton(onClick = { mode = option; store.saveMode(option); zoom = 1f }, enabled = !busy && mode != option) {
                            Text(option.label)
                        }
                    }
                }
                if (mode != MangaReadingMode.VERTICAL) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        TextButton(onClick = { jump = (position - 1).coerceAtLeast(0); zoom = 1f }, enabled = position > 0 && !busy) { Text("上一页") }
                        TextButton(onClick = { zoom = if (zoom >= 3f) 1f else zoom + 1f }) { Text("缩放 ${zoom.toInt()}×") }
                        TextButton(onClick = { jump = (position + 1).coerceAtMost(session.pages.lastIndex); zoom = 1f }, enabled = position < session.pages.lastIndex && !busy) { Text("下一页") }
                    }
                }
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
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
                } else {
                    val pager = rememberPagerState(initialPage = position) { session.pages.size }
                    LaunchedEffect(pager) {
                        snapshotFlow { pager.settledPage }.distinctUntilChanged().collect { setPosition(it) }
                    }
                    LaunchedEffect(jump) { jump?.let { pager.scrollToPage(it); jump = null } }
                    HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(),
                        reverseLayout = mode == MangaReadingMode.RTL, userScrollEnabled = !busy && zoom == 1f) { index ->
                        ReaderImage(store, session, index, vertical = false, zoom = if (index == position) zoom else 1f)
                    }
                }
            }
        }
    }
}

@Composable
private fun ReaderImage(store: MangaReaderStore, session: MangaReaderSession, index: Int, vertical: Boolean, zoom: Float) {
    var image by remember(session.chapterKey, index) { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember(session.chapterKey, index) { mutableStateOf(false) }
    var retry by remember(session.chapterKey, index) { mutableStateOf(0) }
    var pan by remember(session.chapterKey, index, zoom) { mutableStateOf(Offset.Zero) }
    LaunchedEffect(session.chapterKey, index, retry) {
        failed = false
        image = null
        try { image = store.image(session, index, refresh = retry > 0).asImageBitmap() }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
    }
    val bitmap = image
    if (bitmap != null) {
        if (vertical) {
            Image(bitmap, contentDescription = "第 ${index + 1} 页",
                modifier = Modifier.fillMaxWidth().aspectRatio(bitmap.width.toFloat() / bitmap.height),
                contentScale = ContentScale.FillWidth)
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Image(bitmap, contentDescription = "第 ${index + 1} 页",
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        scaleX = zoom; scaleY = zoom
                        translationX = pan.x; translationY = pan.y
                        clip = true
                    }.pointerInput(zoom) {
                        if (zoom > 1f) detectDragGestures { change, delta ->
                            change.consume()
                            val maxX = size.width * (zoom - 1f) / 2
                            val maxY = size.height * (zoom - 1f) / 2
                            pan = Offset((pan.x + delta.x).coerceIn(-maxX, maxX),
                                (pan.y + delta.y).coerceIn(-maxY, maxY))
                        }
                    }, contentScale = ContentScale.Fit)
            }
        }
    } else {
        Box(if (vertical) Modifier.fillMaxWidth().height(320.dp) else Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center) {
            if (failed) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("第 ${index + 1} 页加载失败")
                Button(onClick = { retry++ }) { Text("重试本页") }
            } else CircularProgressIndicator()
        }
    }
}
