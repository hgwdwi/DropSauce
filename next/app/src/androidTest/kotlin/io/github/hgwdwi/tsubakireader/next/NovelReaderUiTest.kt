package io.github.hgwdwi.tsubakireader.next

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.hgwdwi.tsubakireader.next.source.NovelChapter
import io.github.hgwdwi.tsubakireader.next.source.NovelContent
import io.github.hgwdwi.tsubakireader.next.source.NovelContentMode
import io.github.hgwdwi.tsubakireader.next.source.NovelReadingOptions
import io.github.hgwdwi.tsubakireader.next.source.NovelTranslationEngine
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NovelReaderUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val chapter = NovelChapter(
        title = "第一章：开始",
        url = "https://example.invalid/chapter/1",
        order = 0
    )

    private val content = NovelContent(
        title = "第一章：开始",
        text = buildString {
            repeat(100) { index ->
                append("第")
                append(index + 1)
                append("段。")
                append("椿阅是一款面向漫画与轻小说的阅读器，支持舒适排版和自动保存阅读位置。".repeat(3))
                append("\n\n")
            }
        },
        nextPageUrl = null,
        previousPageUrl = null,
        pagesLoaded = 2
    )

    @Test
    fun readerShowsBookChapterTypographyAndChapterNavigation() {
        var previous = 0
        var next = 0
        var closed = 0
        composeRule.setContent {
            MaterialTheme {
                NovelReaderScreen(
                    workTitle = "测试小说",
                    chapter = chapter,
                    content = content,
                    initialProgressPermille = 0,
                    canPrevious = false,
                    canNext = true,
                    onClose = { closed++ },
                    onPrevious = { previous++ },
                    onNext = { next++ },
                    onProgress = { _, _ -> }
                )
            }
        }

        composeRule.onNodeWithText("测试小说").assertIsDisplayed()
        composeRule.onNodeWithTag("novel-reader-chapter-title").assertIsDisplayed()
        composeRule.onNodeWithTag("novel-reader-previous").assertIsNotEnabled()
        composeRule.onNodeWithTag("novel-reader-next").assertIsEnabled()
        composeRule.onNodeWithTag("novel-reader-settings").performClick()
        composeRule.onNodeWithTag("novel-reader-font-size").assertIsDisplayed()
        composeRule.onNodeWithTag("novel-reader-next").performClick()
        composeRule.onNodeWithTag("novel-reader-close").performClick()

        composeRule.runOnIdle {
            assertTrue(next == 1)
            assertTrue(previous == 0)
            assertTrue(closed == 1)
        }
    }


    @Test
    fun translationPanelCanSelectGptAndBilingualMode() {
        composeRule.setContent {
            var options by remember { mutableStateOf(NovelReadingOptions()) }
            MaterialTheme {
                NovelReaderScreen(
                    workTitle = "翻译设置测试",
                    chapter = chapter,
                    content = content,
                    initialProgressPermille = 0,
                    canPrevious = false,
                    canNext = false,
                    onClose = {},
                    onPrevious = {},
                    onNext = {},
                    onProgress = { _, _ -> },
                    readingOptions = options,
                    showTranslationSettings = true,
                    onReadingOptionsChange = { options = it }
                )
            }
        }

        composeRule.onNodeWithTag("novel-reader-translation-settings").performClick()
        composeRule.onNodeWithTag("novel-reader-translation-panel").assertIsDisplayed()
        composeRule.onNodeWithTag("novel-reader-engine-selector").performClick()
        composeRule.onNodeWithTag("novel-reader-engine-GPT").performClick()
        composeRule.onNodeWithTag("novel-reader-mode-selector").performClick()
        composeRule.onNodeWithTag("novel-reader-mode-BILINGUAL").performClick()

        composeRule.onNodeWithText("GPT").assertIsDisplayed()
        composeRule.onNodeWithText("中日对照").assertIsDisplayed()
    }


    @Test
    fun scrollingReportsProgressAndCloseFlushesLatestPosition() {
        val progress = CopyOnWriteArrayList<Int>()
        var closed = false
        composeRule.setContent {
            MaterialTheme {
                NovelReaderScreen(
                    workTitle = "进度测试小说",
                    chapter = chapter,
                    content = content,
                    initialProgressPermille = 0,
                    canPrevious = false,
                    canNext = false,
                    onClose = { closed = true },
                    onPrevious = {},
                    onNext = {},
                    onProgress = { _, value -> progress += value }
                )
            }
        }

        composeRule.onNodeWithTag("novel-reader-scroll").performTouchInput { swipeUp() }
        composeRule.waitUntil(5_000) { progress.any { it > 0 } }
        composeRule.onNodeWithTag("novel-reader-close").performClick()
        composeRule.runOnIdle {
            assertTrue("Close should flush the current reading position", progress.isNotEmpty())
            assertTrue(closed)
        }
    }
}
