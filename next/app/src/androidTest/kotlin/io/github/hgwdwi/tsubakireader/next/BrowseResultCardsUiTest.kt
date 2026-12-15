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
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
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

    @Test
    fun novelReaderSettingsAndParagraphPositionSurviveReopening() {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val store = io.github.hgwdwi.tsubakireader.next.reader.NovelReaderStore(context)
        val old = store.preferences()
        val default = io.github.hgwdwi.tsubakireader.next.reader.NovelReaderPreferences()
        val chapterKey = "novel-resume-fixture:" + java.util.UUID.randomUUID()
        val text = (0..39).joinToString("\n") { "独立段落 $it：" + "测试正文。".repeat(20) }
        val contentKey = io.github.hgwdwi.tsubakireader.next.reader.novelReaderDigest("false:" + text)
        var reading by androidx.compose.runtime.mutableStateOf(true)
        try {
            store.savePreferences(default)
            composeRule.setContent {
                MaterialTheme {
                    if (reading) {
                        io.github.hgwdwi.tsubakireader.next.reader.NovelReaderScreen(
                            bookTitle = "阅读位置测试", chapterKey = chapterKey, chapterTitle = "测试章节",
                            content = io.github.hgwdwi.tsubakireader.next.source.NovelContent(
                                "测试章节", text, null, null
                            ),
                            busy = false, errorMessage = "", canPrevious = false, canNext = false,
                            onClose = { reading = false }, onPrevious = {}, onNext = {}, onRetry = {}
                        )
                    } else {
                        androidx.compose.material3.Button(onClick = { reading = true }) {
                            androidx.compose.material3.Text("重新打开")
                        }
                    }
                }
            }
            composeRule.onNodeWithTag("novel-settings").performClick()
            composeRule.onNodeWithTag("novel-font-size").performSemanticsAction(
                androidx.compose.ui.semantics.SemanticsActions.SetProgress
            ) { it(24f) }
            composeRule.onNodeWithTag("novel-font-SERIF").performClick()
            composeRule.onNodeWithTag("novel-theme-LIGHT").performClick()
            composeRule.onNodeWithTag("novel-settings-done").performClick()
            assertEquals(24, store.preferences().fontSize)
            assertEquals(io.github.hgwdwi.tsubakireader.next.reader.NovelReaderFont.SERIF, store.preferences().font)
            assertEquals(io.github.hgwdwi.tsubakireader.next.reader.NovelReaderTheme.LIGHT, store.preferences().theme)
            composeRule.onNodeWithTag("novel-reader-content").performScrollToIndex(12)
            composeRule.onNodeWithText("独立段落 12：", substring = true).assertIsDisplayed()
            composeRule.onNodeWithText("返回").performClick()
            composeRule.waitForIdle()
            assertEquals(12, store.restore(chapterKey, contentKey, "different-layout", 40).first)
            assertEquals(0, store.restore(chapterKey, contentKey, "different-layout", 40).second)
            assertEquals(0 to 0, store.restore(chapterKey, "changed-content", "different-layout", 40))
            assertEquals(0 to 0, store.restore(chapterKey + ":different-work", contentKey, "different-layout", 40))
            composeRule.onNodeWithText("重新打开").performClick()
            composeRule.onNodeWithText("独立段落 12：", substring = true).assertIsDisplayed()
            composeRule.onNodeWithText("返回").performClick()
        } finally {
            composeRule.runOnIdle { reading = false }
            store.savePreferences(old)
        }
    }
}
