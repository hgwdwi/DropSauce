package io.github.hgwdwi.tsubakireader.next

import android.util.Log
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Exercises the real Keiyoushi catalogue through the app UI.
 *
 * This test only reads the signed repository index and filters metadata. It deliberately does
 * not download, install, instantiate, or execute any third-party extension APK.
 */
@RunWith(AndroidJUnit4::class)
class MihonExtensionCatalogUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun loadsRealKeiyoushiCatalogAndFiltersChineseExtensionsWithoutExecutingApks() {
        composeRule.waitUntil(30_000) {
            composeRule.onAllNodesWithText("书架").fetchSemanticsNodes().isNotEmpty()
        }

        val mainList = composeRule.onNodeWithTag("main-list")
        composeRule.onNodeWithTag("navigation-tab-browse").performClick()
        mainList.performScrollToNode(hasTestTag("browse-section-extensions"))
        composeRule.onNodeWithTag("browse-section-extensions").performClick()
        mainList.performScrollToNode(hasTestTag("extension-repo-copy3000"))
        composeRule.onNodeWithTag("extension-repo-copy3000").performClick()
        composeRule.onNodeWithTag("extension-current-repo").assertTextEquals("当前仓库：Copy3000 / 热漫")
        composeRule.onNodeWithTag("extension-repo-keiyoushi").performClick()
        composeRule.onNodeWithTag("extension-current-repo").assertTextEquals("当前仓库：Keiyoushi")
        composeRule.onNodeWithTag("extension-catalog-custom-repo-toggle").performClick()
        assertTrue("Custom repository input should expand on demand",
            composeRule.onAllNodesWithTag("extension-custom-repo-url").fetchSemanticsNodes().isNotEmpty())
        composeRule.onNodeWithTag("extension-catalog-custom-repo-toggle").performClick()
        mainList.performScrollToNode(hasTestTag("extension-catalog-load"))
        composeRule.onNodeWithTag("extension-catalog-load").performClick()

        composeRule.waitUntil(90_000) {
            val status = readCatalogStatus().orEmpty()
            status.contains("个扩展条目") ||
                (status.isNotBlank() && status != "尚未加载 Mihon 扩展仓库" &&
                    !status.contains("正在读取"))
        }
        val catalogStatus = readCatalogStatus().orEmpty()
        assertTrue("Keiyoushi catalogue load failed: $catalogStatus",
            catalogStatus.contains("个扩展条目"))
        mainList.performScrollToNode(hasTestTag("extension-catalog-query"))
        composeRule.waitUntil(15_000) {
            composeRule.onAllNodesWithTag("extension-catalog-query").fetchSemanticsNodes().isNotEmpty()
        }
        mainList.performScrollToNode(hasTestTag("extension-catalog-count"))

        val initial = readCatalogCount()
        assertTrue("Keiyoushi catalogue returned no manga extensions", initial.second > 0)
        assertTrue("Unfiltered catalogue count should match the manga index", initial.first == initial.second)

        mainList.performScrollToNode(hasTestTag("extension-catalog-language-filter"))
        composeRule.onNodeWithTag("extension-catalog-language-filter").performClick()
        composeRule.onNodeWithTag("extension-language-option-chinese").performClick()
        composeRule.onNodeWithTag("extension-catalog-language-filter").assertTextEquals("中文")
        val chinese = readCatalogCount()
        assertTrue("Chinese language filter returned no results", chinese.first > 0)
        assertTrue("Chinese language filter did not narrow the catalogue", chinese.first < initial.second)

        mainList.performScrollToNode(hasTestTag("extension-catalog-query"))
        composeRule.onNodeWithTag("extension-catalog-query")
            .performTextInput("eu.kanade.tachiyomi.extension.zh.baozimhorg")
        composeRule.waitUntil(30_000) {
            readCatalogCountOrNull()?.first == 1 &&
                composeRule.onAllNodesWithTag("extension-catalog-item-eu.kanade.tachiyomi.extension.zh.baozimhorg").fetchSemanticsNodes().isNotEmpty()
        }
        val packageFiltered = readCatalogCount()
        assertTrue("Exact package-name search should return exactly one GoDa catalogue entry", packageFiltered.first == 1)
        composeRule.onNodeWithTag("extension-catalog-item-eu.kanade.tachiyomi.extension.zh.baozimhorg").fetchSemanticsNode()
        composeRule.onNodeWithTag("extension-apk-status").assertTextEquals("尚未下载或验证扩展 APK")

        Log.i(
            "MangaAcceptance",
            "LIVE_CATALOG_UI_PASS total=${initial.second} chinese=${chinese.first} " +
                "package_filtered=${packageFiltered.first} third_party_executed=NO"
        )
    }

    private fun readCatalogStatus(): String? = runCatching {
        val nodes = composeRule.onAllNodesWithTag("extension-catalog-status").fetchSemanticsNodes()
        val node = nodes.singleOrNull() ?: return@runCatching null
        node.config[SemanticsProperties.Text].joinToString("") { it.text }
    }.getOrNull()

    private fun readCatalogCount(): Pair<Int, Int> =
        readCatalogCountOrNull() ?: error("Mihon catalogue count is not available")

    private fun readCatalogCountOrNull(): Pair<Int, Int>? = runCatching {
        val nodes = composeRule.onAllNodesWithTag("extension-catalog-count").fetchSemanticsNodes()
        val node = nodes.singleOrNull() ?: return@runCatching null
        val label = node.config[SemanticsProperties.Text].joinToString("") { it.text }
        val match = Regex("""显示\s*(\d+)\s*/\s*(\d+)\s*个漫画扩展""").find(label)
            ?: return@runCatching null
        match.groupValues[1].toInt() to match.groupValues[2].toInt()
    }.getOrNull()
}
