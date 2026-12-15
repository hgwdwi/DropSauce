package io.github.hgwdwi.tsubakireader.next.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.hgwdwi.tsubakireader.next.source.NovelContent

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
    BackHandler { if (!busy) onClose() }
    Scaffold(
        modifier = Modifier.fillMaxSize().testTag("novel-reader-screen"),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(chapterTitle, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        Text(bookTitle, style = MaterialTheme.typography.labelSmall, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                },
                navigationIcon = { TextButton(onClick = onClose, enabled = !busy) { Text("返回") } },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 2.dp) {
                Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = onPrevious, enabled = !busy && canPrevious) { Text("上一章") }
                    TextButton(onClick = onNext, enabled = !busy && canNext) { Text("下一章") }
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
            key(chapterKey) {
                val paragraphs = androidx.compose.runtime.remember(content.text) {
                    content.text.lineSequence().map(String::trim)
                        .filter(String::isNotEmpty).flatMap { it.chunked(4000).asSequence() }.toList()
                }
                LazyColumn(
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
                        Text(paragraph, style = MaterialTheme.typography.bodyLarge.copy(
                            fontSize = 18.sp, lineHeight = 30.sp))
                    }
                }
            }
        }
    }
}
