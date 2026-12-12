package io.github.hgwdwi.tsubakireader.next

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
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
}
