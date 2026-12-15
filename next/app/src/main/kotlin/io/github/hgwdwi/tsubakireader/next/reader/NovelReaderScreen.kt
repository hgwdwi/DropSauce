package io.github.hgwdwi.tsubakireader.next.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.hgwdwi.tsubakireader.next.source.NovelContent
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NovelReaderScreen(
    bookTitle: String,
    chapterKey: String,
    chapterTitle: String,
    content: NovelContent?,
    busy: Boolean,
    errorMessage: String,
    canPrevious: Boolean,
    canNext: Boolean,
    onClose: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onRetry: () -> Unit,
) {
    val context = LocalContext.current
    val store = remember(context) { NovelReaderStore(context) }
    var preferences by remember(store) { mutableStateOf(store.preferences()) }
    var settings by remember { mutableStateOf(false) }
    fun update(value: NovelReaderPreferences) {
        preferences = value.normalized()
        store.savePreferences(preferences)
    }
    val background = when (preferences.theme) {
        NovelReaderTheme.SYSTEM -> MaterialTheme.colorScheme.background
        NovelReaderTheme.LIGHT -> Color(0xFFFDFCF9)
        NovelReaderTheme.SEPIA -> Color(0xFFF2E7CE)
        NovelReaderTheme.DARK -> Color(0xFF17191C)
    }
    val foreground = when (preferences.theme) {
        NovelReaderTheme.SYSTEM -> MaterialTheme.colorScheme.onBackground
        NovelReaderTheme.LIGHT -> Color(0xFF222222)
        NovelReaderTheme.SEPIA -> Color(0xFF403624)
        NovelReaderTheme.DARK -> Color(0xFFE2E2DF)
    }
    val fontFamily = when (preferences.font) {
        NovelReaderFont.SYSTEM -> MaterialTheme.typography.bodyLarge.fontFamily
        NovelReaderFont.SERIF -> FontFamily.Serif
        NovelReaderFont.SANS_SERIF -> FontFamily.SansSerif
    }

    BackHandler {
        if (settings) settings = false else if (!busy) onClose()
    }
    if (settings) ModalBottomSheet(onDismissRequest = { settings = false }) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("阅读设置", style = MaterialTheme.typography.titleLarge)
            Text("字号 ${preferences.fontSize} sp")
            Slider(value = preferences.fontSize.toFloat(), onValueChange = {
                update(preferences.copy(fontSize = it.toInt()))
            }, valueRange = 14f..32f, steps = 17,
                modifier = Modifier.testTag("novel-font-size"))
            Text("行距 ${preferences.lineSpacing / 10f} 倍")
            Slider(value = preferences.lineSpacing.toFloat(), onValueChange = {
                update(preferences.copy(lineSpacing = it.toInt()))
            }, valueRange = 12f..22f, steps = 9,
                modifier = Modifier.testTag("novel-line-spacing"))
            Text("字体")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                NovelReaderFont.entries.forEach { font ->
                    FilterChip(selected = preferences.font == font, onClick = {
                        update(preferences.copy(font = font))
                    }, label = { Text(font.label) }, modifier = Modifier.testTag("novel-font-${font.name}"))
                }
            }
            Text("阅读主题")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                NovelReaderTheme.entries.forEach { theme ->
                    FilterChip(selected = preferences.theme == theme, onClick = {
                        update(preferences.copy(theme = theme))
                    }, label = { Text(theme.label) }, modifier = Modifier.testTag("novel-theme-${theme.name}"))
                }
            }
            TextButton(onClick = { update(NovelReaderPreferences()) }) { Text("恢复默认") }
            TextButton(onClick = { settings = false }, modifier = Modifier.testTag("novel-settings-done")) {
                Text("完成")
            }
        }
    }
    Scaffold(
        modifier = Modifier.fillMaxSize().testTag("novel-reader-screen"),
        containerColor = background,
        contentColor = foreground,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = background, titleContentColor = foreground),
                title = {
                    Column {
                        Text(chapterTitle, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        Text(bookTitle, style = MaterialTheme.typography.labelSmall, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                },
                navigationIcon = { TextButton(onClick = onClose, enabled = !busy) { Text("返回", color = foreground) } },
                actions = { TextButton(onClick = { settings = true }, modifier = Modifier.testTag("novel-settings")) {
                    Text("设置", color = foreground)
                } },
            )
        },
        bottomBar = {
            Surface(color = background, contentColor = foreground, tonalElevation = 2.dp) {
                Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = onPrevious, enabled = !busy && canPrevious,
                        colors = ButtonDefaults.textButtonColors(contentColor = foreground)) { Text("上一章") }
                    TextButton(onClick = onNext, enabled = !busy && canNext,
                        colors = ButtonDefaults.textButtonColors(contentColor = foreground)) { Text("下一章") }
                }
            }
        }
    ) { padding ->
        if (busy || content == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                if (busy) CircularProgressIndicator()
                else Column(horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(20.dp)) {
                    Text(errorMessage.ifBlank { "正文加载失败" })
                    Button(onClick = onRetry) { Text("重试正文") }
                }
            }
        } else {
            key(chapterKey, content.text, content.isTruncated) {
                val paragraphs = remember(content.text) {
                    content.text.lineSequence().map(String::trim)
                        .filter(String::isNotEmpty).flatMap { it.chunked(4000).asSequence() }.toList()
                }
                val contentKey = remember(content.text, content.isTruncated) {
                    novelReaderDigest(content.isTruncated.toString() + ":" + content.text)
                }
                val configuration = LocalConfiguration.current
                val density = LocalDensity.current
                val layoutKey = preferences.layoutKey(configuration.screenWidthDp, density.density, density.fontScale)
                val itemCount = paragraphs.size + if (content.isTruncated) 1 else 0
                val restored = remember(chapterKey, contentKey) {
                    store.restore(chapterKey, contentKey, layoutKey, itemCount)
                }
                val state = rememberLazyListState(restored.first, restored.second)
                val latestLayout by rememberUpdatedState(layoutKey)
                LaunchedEffect(state, chapterKey, contentKey, layoutKey) {
                    snapshotFlow { state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset }
                        .collectLatest { (index, offset) ->
                            delay(300)
                            store.save(chapterKey, contentKey, layoutKey, index, offset, itemCount)
                        }
                }
                DisposableEffect(state, chapterKey, contentKey) {
                    onDispose {
                        store.save(chapterKey, contentKey, latestLayout, state.firstVisibleItemIndex,
                            state.firstVisibleItemScrollOffset, itemCount)
                    }
                }
                LazyColumn(
                    state = state,
                    modifier = Modifier.fillMaxSize().padding(padding).testTag("novel-reader-content"),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (content.isTruncated) item {
                        Text("正文分页未完整结束，以下为已加载内容。",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall)
                    }
                    items(paragraphs) { paragraph ->
                        Text(paragraph, color = foreground, style = MaterialTheme.typography.bodyLarge.copy(
                            fontSize = preferences.fontSize.sp,
                            lineHeight = (preferences.fontSize * preferences.lineSpacing / 10f).sp,
                            fontFamily = fontFamily))
                    }
                }
            }
        }
    }
}
