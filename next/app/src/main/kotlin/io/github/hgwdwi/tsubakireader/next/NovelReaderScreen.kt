package io.github.hgwdwi.tsubakireader.next

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.hgwdwi.tsubakireader.next.source.NovelChapter
import io.github.hgwdwi.tsubakireader.next.source.NovelContent
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import androidx.compose.runtime.withFrameNanos
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NovelReaderScreen(
    workTitle: String,
    chapter: NovelChapter,
    content: NovelContent,
    initialProgressPermille: Int,
    canPrevious: Boolean,
    canNext: Boolean,
    onClose: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onProgress: (chapterUrl: String, progressPermille: Int) -> Unit
) {
    val scrollState = rememberScrollState()
    var fontSize by remember { mutableFloatStateOf(18f) }
    var typographyExpanded by remember { mutableStateOf(false) }
    var progressPermille by remember { mutableIntStateOf(initialProgressPermille.coerceIn(0, 1000)) }
    var progressRestored by remember { mutableStateOf(false) }
    val latestOnProgress by rememberUpdatedState(onProgress)

    LaunchedEffect(chapter.url, content.text, initialProgressPermille) {
        progressRestored = false
        scrollState.scrollTo(0)
        withFrameNanos { }
        withFrameNanos { }
        val max = scrollState.maxValue
        val restored = if (max > 0) {
            (max * initialProgressPermille.coerceIn(0, 1000) / 1000f).roundToInt().coerceIn(0, max)
        } else 0
        if (restored > 0) scrollState.scrollTo(restored)
        progressPermille = if (max > 0) {
            (restored * 1000f / max).roundToInt().coerceIn(0, 1000)
        } else 0
        progressRestored = true
    }

    LaunchedEffect(chapter.url, content.text) {
        snapshotFlow { Triple(scrollState.value, scrollState.maxValue, progressRestored) }
            .distinctUntilChanged()
            .filter { it.third && it.second > 0 }
            .debounce(800)
            .collectLatest { (offset, max, _) ->
                val value = (offset * 1000f / max).roundToInt().coerceIn(0, 1000)
                progressPermille = value
                latestOnProgress(chapter.url, value)
            }
    }

    fun saveCurrentPosition() {
        val max = scrollState.maxValue
        val value = if (max > 0) {
            (scrollState.value * 1000f / max).roundToInt().coerceIn(0, 1000)
        } else 0
        progressPermille = value
        latestOnProgress(chapter.url, value)
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().testTag("novel-reader-screen"),
        topBar = {
            TopAppBar(
                navigationIcon = {
                    TextButton(
                        onClick = {
                            saveCurrentPosition()
                            onClose()
                        },
                        modifier = Modifier.testTag("novel-reader-close")
                    ) { Text("返回") }
                },
                title = {
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(workTitle, maxLines = 1, style = MaterialTheme.typography.titleSmall)
                        Text(
                            chapter.title,
                            maxLines = 1,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    TextButton(
                        onClick = { typographyExpanded = !typographyExpanded },
                        modifier = Modifier.testTag("novel-reader-settings")
                    ) { Text("Aa") }
                }
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    LinearProgressIndicator(
                        progress = progressPermille / 1000f,
                        modifier = Modifier.fillMaxWidth().testTag("novel-reader-progress")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("${progressPermille / 10}%", style = MaterialTheme.typography.labelSmall)
                        Text("${content.pagesLoaded} 页已加载", style = MaterialTheme.typography.labelSmall)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        TextButton(
                            onClick = {
                                saveCurrentPosition()
                                onPrevious()
                            },
                            enabled = canPrevious,
                            modifier = Modifier.testTag("novel-reader-previous")
                        ) { Text("上一章") }
                        Button(
                            onClick = {
                                saveCurrentPosition()
                                onNext()
                            },
                            enabled = canNext,
                            modifier = Modifier.testTag("novel-reader-next")
                        ) { Text("下一章") }
                    }
                }
            }
        }
    ) { insets ->
        Column(
            modifier = Modifier.fillMaxSize().padding(insets),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            if (typographyExpanded) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("字号 ${fontSize.roundToInt()}sp", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = fontSize,
                        onValueChange = { fontSize = it },
                        valueRange = 16f..32f,
                        steps = 7,
                        modifier = Modifier.fillMaxWidth().testTag("novel-reader-font-size")
                    )
                }
            }
            if (content.isTruncated) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text(
                        "本章超过当前安全分页上限，已显示前 ${content.pagesLoaded} 页；剩余内容暂未加载。",
                        modifier = Modifier.padding(10.dp),
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            val horizontalPadding = (LocalConfiguration.current.screenWidthDp * 0.07f).dp
            Column(
                modifier = Modifier.fillMaxSize()
                    .verticalScroll(scrollState)
                    .testTag("novel-reader-scroll")
                    .padding(horizontal = horizontalPadding, vertical = 22.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Text(
                    chapter.title,
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().testTag("novel-reader-chapter-title")
                )
                SelectionContainer {
                    Text(
                        content.text,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontSize = fontSize.sp,
                            lineHeight = (fontSize * 1.85f).sp
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("novel-reader-text")
                    )
                }
            }
        }
    }
}
