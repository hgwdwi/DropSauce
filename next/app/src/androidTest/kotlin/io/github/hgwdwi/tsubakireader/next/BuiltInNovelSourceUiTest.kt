package io.github.hgwdwi.tsubakireader.next

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsEnabled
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
import io.github.hgwdwi.tsubakireader.next.source.NoveliaNovelSourceEngine
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BuiltInNovelSourceUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun firstLaunchSeedsBuiltInEsjSourceAndOneTapTestEnablesIt() {
        val builtIns = BuiltInNovelSourceCatalog.records()
        val source = builtIns.single { it.name.startsWith("ESJ Zone") }
        val novelia = builtIns.single { it.name == NoveliaNovelSourceEngine.BUILTIN_NAME }
        val sourceCardTag = "novel-source-${source.id}"
        val noveliaCardTag = "novel-source-${novelia.id}"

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
                database.sourceDao().getAll().map { it.id }.containsAll(builtIns.map { it.id })
            }
        }
        mainList.performScrollToNode(hasTestTag(sourceCardTag))
        composeRule.onNodeWithTag(sourceCardTag).fetchSemanticsNode()
        composeRule.onNodeWithText("ESJ Zone 标签搜索（内置）").fetchSemanticsNode()
        composeRule.onNodeWithText("分类：NOVEL_LEGADO · 规则兼容：BASIC_CSS_GET · 状态：IMPORTED_UNVERIFIED").fetchSemanticsNode()
        composeRule.onNodeWithTag("novel-source-test-${source.id}").fetchSemanticsNode()
        composeRule.onNodeWithTag("novel-source-enabled-${source.id}").assertIsNotEnabled()
        composeRule.onNodeWithTag("novel-source-use-${source.id}").assertIsNotEnabled()

        mainList.performScrollToNode(hasTestTag(noveliaCardTag))
        composeRule.onNodeWithTag(noveliaCardTag).fetchSemanticsNode()
        composeRule.onNodeWithText(NoveliaNovelSourceEngine.BUILTIN_NAME).fetchSemanticsNode()
        composeRule.onNodeWithText("分类：NOVEL_LEGADO · 规则兼容：NOVELIA_API_V1 · 状态：IMPORTED_UNVERIFIED").fetchSemanticsNode()
        composeRule.onNodeWithTag("novel-source-test-${novelia.id}").fetchSemanticsNode()
        composeRule.onNodeWithTag("novel-source-enabled-${novelia.id}").assertIsNotEnabled()
        composeRule.onNodeWithTag("novel-source-use-${novelia.id}").assertIsNotEnabled()

        mainList.performScrollToNode(hasTestTag("browse-section-novels"))
        composeRule.onNodeWithTag("browse-section-novels").performClick()
        mainList.performScrollToNode(hasTestTag("novel-search-title"))
        composeRule.onNodeWithTag("novel-search-title").fetchSemanticsNode()
        composeRule.onNodeWithTag("novel-source-selector").assertIsNotEnabled()
        composeRule.onNodeWithTag("novel-source-empty-state").fetchSemanticsNode()

        // Return to source management. The built-in static-only source gets a one-tap
        // test-and-enable flow; imported community rules keep the manual enable gate.
        mainList.performScrollToNode(hasTestTag("browse-section-sources"))
        composeRule.onNodeWithTag("browse-section-sources").performClick()
        mainList.performScrollToNode(hasTestTag(sourceCardTag))
        composeRule.onNodeWithTag("novel-source-test-${source.id}").performClick()

        composeRule.waitUntil(90_000) {
            runBlocking(Dispatchers.IO) {
                database.sourceDao().getAll().singleOrNull { it.id == source.id }?.let {
                    it.verificationState == "CONTENT_PASSED" && it.enabled
                } == true
            }
        }
        composeRule.waitUntil(20_000) {
            runCatching {
                composeRule.onNodeWithTag("novel-source-selector").assertIsEnabled()
                true
            }.getOrDefault(false)
        }
        composeRule.onNodeWithTag("novel-source-selector").assertIsEnabled()
        composeRule.onNodeWithText("ESJ Zone 标签搜索（内置）").fetchSemanticsNode()
    }
}
