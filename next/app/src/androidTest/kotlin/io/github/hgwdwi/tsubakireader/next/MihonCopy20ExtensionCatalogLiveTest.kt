package io.github.hgwdwi.tsubakireader.next

import android.util.Log
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Reads the live Copy20 legacy index through the app's pinned repository preset.
 * The repository signer is checked by MainActivity before entries become visible.
 * No APK is downloaded, installed, instantiated, or executed.
 */
@RunWith(AndroidJUnit4::class)
class MihonCopy20ExtensionCatalogLiveTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun loadsPinnedCopy20LegacyIndexAndSurfacesCopyMangaWarningWithoutExecutingApks() {
        composeRule.waitUntil(30_000) {
            composeRule.onAllNodesWithText("书架").fetchSemanticsNodes().isNotEmpty()
        }

        val mainList = composeRule.onNodeWithTag("main-list")
        mainList.performScrollToNode(hasTestTag("navigation-tab-browse"))
        composeRule.onNodeWithTag("navigation-tab-browse").performClick()
        mainList.performScrollToNode(hasTestTag("browse-section-extensions"))
        composeRule.onNodeWithTag("browse-section-extensions").performClick()

        mainList.performScrollToNode(hasTestTag("extension-catalog-load"))
        composeRule.onNodeWithText("CopyManga Copy20").performClick()
        composeRule.onNodeWithTag("extension-catalog-load").performClick()

        composeRule.waitUntil(90_000) {
            val status = catalogStatus().orEmpty()
            status.contains("TheNano") ||
                (status.isNotBlank() && status != "尚未加载 Mihon 扩展仓库" &&
                    !status.contains("正在读取"))
        }
        val status = catalogStatus().orEmpty()
        assertTrue("Pinned Copy20 repo.json/index.min.json load failed: $status",
            status.contains("TheNano") && status.contains("读取") && status.contains("个扩展条目"))

        mainList.performScrollToNode(hasTestTag("extension-catalog-count"))
        val count = catalogCount()
        assertTrue("Copy20 should expose at least five current extension records: $count", count.second >= 5)
        assertTrue("All current Copy20 entries should be manga extensions: $count", count.first == count.second)

        mainList.performScrollToNode(hasTestTag("extension-catalog-query"))
        composeRule.onNodeWithTag("extension-catalog-query")
            .performTextInput("eu.kanade.tachiyomi.extension.zh.copymanga")
        val packageTag = "extension-catalog-item-eu.kanade.tachiyomi.extension.zh.copymanga"
        composeRule.waitUntil(30_000) {
            catalogCountOrNull()?.first == 1 &&
                composeRule.onAllNodesWithTag(packageTag).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(packageTag).fetchSemanticsNode()
        composeRule.onNodeWithText("站点：拷贝漫画").fetchSemanticsNode()
        composeRule.onNodeWithText("18+", substring = true).fetchSemanticsNode()

        composeRule.onNodeWithTag("extension-apk-status")
            .assertTextEquals("尚未下载或验证扩展 APK")
        val staging = File(composeRule.activity.cacheDir, "mihon-extension-staging")
        assertTrue(
            "Catalog-only acceptance must not stage a third-party APK",
            staging.listFiles().orEmpty().none {
                it.isFile && it.name.startsWith("eu.kanade.tachiyomi.extension.zh.copymanga")
            }
        )

        Log.i(
            "MangaAcceptance",
            "LIVE_COPY20_CATALOG_PASS store=TheNano entries=${count.second} " +
                "copyManga=PASS signer=PINNED nsfw=VISIBLE apk_downloaded=NO third_party_executed=NO"
        )
    }

    private fun catalogStatus(): String? = runCatching {
        val nodes = composeRule.onAllNodesWithTag("extension-catalog-status").fetchSemanticsNodes()
        val node = nodes.singleOrNull() ?: return@runCatching null
        node.config[SemanticsProperties.Text].joinToString("") { it.text }
    }.getOrNull()

    private fun catalogCount(): Pair<Int, Int> =
        catalogCountOrNull() ?: error("Copy20 catalogue count is not available")

    private fun catalogCountOrNull(): Pair<Int, Int>? = runCatching {
        val nodes = composeRule.onAllNodesWithTag("extension-catalog-count").fetchSemanticsNodes()
        val node = nodes.singleOrNull() ?: return@runCatching null
        val label = node.config[SemanticsProperties.Text].joinToString("") { it.text }
        val match = Regex("""显示\\s*(\\d+)\\s*/\\s*(\\d+)\\s*个漫画扩展""").find(label)
            ?: return@runCatching null
        match.groupValues[1].toInt() to match.groupValues[2].toInt()
    }.getOrNull()
}
