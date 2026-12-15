package io.github.hgwdwi.tsubakireader.next

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4

@RunWith(AndroidJUnit4::class)
class BrowseResultCardsUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun novelAndMangaResultsShareCoverFirstLayoutAndOpenAction() {
        var opened = 0
        composeRule.setContent {
            MaterialTheme {
                Column {
                    WorkSearchResultCard(
                        familyLabel = "小说",
                        title = "Fixture Novel",
                        author = "测试作者",
                        latestChapter = "第十章",
                        coverUrl = null,
                        cardTestTag = "novel-result-Fixture Novel",
                        openTestTag = "novel-result-open-Fixture Novel",
                        openLabel = "查看详情与目录",
                        enabled = true,
                        onOpen = { opened++ }
                    )
                    WorkSearchResultCard(
                        familyLabel = "漫画",
                        title = "Fixture Manga",
                        author = "测试画师",
                        latestChapter = "第十话",
                        coverUrl = null,
                        cardTestTag = "manga-result-Fixture Manga",
                        openTestTag = "manga-result-open-Fixture Manga",
                        openLabel = "打开漫画",
                        enabled = true,
                        onOpen = { opened += 10 }
                    )
                }
            }
        }

        composeRule.onNodeWithTag("novel-result-Fixture Novel").assertIsDisplayed()
        composeRule.onNodeWithTag("novel-result-Fixture Novel-cover-placeholder").assertIsDisplayed()
        composeRule.onNodeWithTag("manga-result-Fixture Manga").assertIsDisplayed()
        composeRule.onNodeWithTag("manga-result-Fixture Manga-cover-placeholder").assertIsDisplayed()

        composeRule.onNodeWithTag("novel-result-open-Fixture Novel").performClick()
        composeRule.onNodeWithTag("manga-result-open-Fixture Manga").performClick()
        composeRule.runOnIdle { assertEquals(11, opened) }
    }

    @Test
    fun novelDetailResumeOpensDedicatedReaderAndNavigatesChapters() {
        var reading by androidx.compose.runtime.mutableStateOf(false)
        var chapter by androidx.compose.runtime.mutableStateOf(1)
        var opened = 0
        composeRule.setContent {
            MaterialTheme {
                if (!reading) {
                    NovelDetailPanel(
                        detail = io.github.hgwdwi.tsubakireader.next.source.NovelDetail(
                            "fixture", "Fixture Novel", "测试作者", null, null, "https://example.test/toc"
                        ),
                        sourceName = "Fixture",
                        chapterCount = 2,
                        isFavorite = true,
                        onFavorite = {},
                        resumeChapterTitle = "第一章",
                        hasReadingProgress = true,
                        onRead = { opened++; reading = true }
                    )
                } else {
                    val title = if (chapter == 1) "第一章" else "第二章"
                    io.github.hgwdwi.tsubakireader.next.reader.NovelReaderScreen(
                        bookTitle = "Fixture Novel",
                        chapterKey = chapter.toString(),
                        chapterTitle = title,
                        content = io.github.hgwdwi.tsubakireader.next.source.NovelContent(
                            title, if (chapter == 1) "第一章正文" else "第二章正文", null, null
                        ),
                        busy = false,
                        errorMessage = "",
                        canPrevious = chapter > 1,
                        canNext = chapter < 2,
                        onClose = { reading = false },
                        onPrevious = { chapter-- },
                        onNext = { chapter++ },
                        onRetry = {}
                    )
                }
            }
        }
        composeRule.onNodeWithText("继续阅读").assertIsDisplayed()
        composeRule.onNodeWithTag("novel-detail-resume").performClick()
        composeRule.onNodeWithTag("novel-reader-screen").assertIsDisplayed()
        composeRule.onNodeWithText("第一章正文").assertIsDisplayed()
        composeRule.onNodeWithText("上一章").assertIsNotEnabled()
        composeRule.onNodeWithText("下一章").performClick()
        composeRule.onNodeWithText("第二章正文").assertIsDisplayed()
        composeRule.onNodeWithText("下一章").assertIsNotEnabled()
        composeRule.onNodeWithText("上一章").performClick()
        composeRule.onNodeWithText("第一章正文").assertIsDisplayed()
        composeRule.onNodeWithText("返回").performClick()
        composeRule.onNodeWithTag("novel-detail-panel").assertIsDisplayed()
        composeRule.runOnIdle { assertEquals(1, opened) }
    }
}
