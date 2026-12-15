package io.github.hgwdwi.tsubakireader.next

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hgwdwi.tsubakireader.next.data.ReaderDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.hgwdwi.tsubakireader.next.source.BuiltInNovelSourceCatalog
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BuiltInNovelSourceUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun firstLaunchSeedsBuiltInEsjSourceButRequiresVerificationBeforeSearch() {
        val source = BuiltInNovelSourceCatalog.records().single()
        val sourceCardTag = "novel-source-${source.id}"

        composeRule.waitUntil(20_000) {
            composeRule.onAllNodesWithTag("navigation-tab-browse").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("navigation-tab-browse").performClick()

        val mainList = composeRule.onNodeWithTag("main-list")
        mainList.performScrollToNode(hasTestTag("browse-section-sources"))
        composeRule.onNodeWithTag("browse-section-sources").performClick()

        val database = ReaderDatabase.get(InstrumentationRegistry.getInstrumentation().targetContext)
        composeRule.waitUntil(20_000) {
            runBlocking(Dispatchers.IO) {
                database.sourceDao().getAll().any { it.id == source.id }
            }
        }
        mainList.performScrollToNode(hasTestTag(sourceCardTag))
        composeRule.onNodeWithTag(sourceCardTag).fetchSemanticsNode()
        composeRule.onNodeWithText("ESJ Zone 标签搜索（内置）").fetchSemanticsNode()
        composeRule.onNodeWithTag("source-status-${source.id}").assertTextEquals("类型：小说书源 · 引擎：基础 CSS / GET · 状态：待完整验收")
        composeRule.onNodeWithTag("novel-source-test-${source.id}").fetchSemanticsNode()
        composeRule.onNodeWithTag("novel-source-enabled-${source.id}").assertIsNotEnabled()
        composeRule.onNodeWithTag("novel-source-use-${source.id}").assertIsNotEnabled()

        mainList.performScrollToNode(hasTestTag("browse-section-novels"))
        composeRule.onNodeWithTag("browse-section-novels").performClick()
        mainList.performScrollToNode(hasTestTag("novel-search-title"))
        composeRule.onNodeWithTag("novel-search-title").fetchSemanticsNode()
        composeRule.onNodeWithTag("novel-source-selector").assertIsNotEnabled()
        composeRule.onNodeWithTag("novel-source-empty-state").fetchSemanticsNode()
    }
}
