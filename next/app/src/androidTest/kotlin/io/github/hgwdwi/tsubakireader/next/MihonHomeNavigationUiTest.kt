package io.github.hgwdwi.tsubakireader.next

import android.content.ContentValues
import android.graphics.Bitmap
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MihonHomeNavigationUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun homeUsesFiveMihonStyleTabsAndNestedBrowseSections() {
        composeRule.waitUntil(20_000) {
            composeRule.onAllNodesWithText("书架").fetchSemanticsNodes().isNotEmpty()
        }

        val mainList = composeRule.onNodeWithTag("main-list")
        captureScreenshot("library-default")
        assertTrue(
            "Mihon-style library should keep category chips collapsed by default",
            composeRule.onAllNodesWithTag("library-category-filters").fetchSemanticsNodes().isEmpty()
        )
        composeRule.onNodeWithTag("library-search-toggle").performClick()
        composeRule.onNodeWithTag("library-search").fetchSemanticsNode()
        composeRule.onNodeWithTag("library-search-toggle").performClick()
        composeRule.onNodeWithTag("library-filter-toggle").performClick()
        composeRule.onNodeWithTag("library-category-filters").fetchSemanticsNode()
        composeRule.onNodeWithTag("library-category-all").fetchSemanticsNode()
        captureScreenshot("library-filter-expanded")
        composeRule.onNodeWithTag("library-layout-list").fetchSemanticsNode()
        composeRule.onNodeWithTag("library-layout-list").performClick()
        composeRule.onNodeWithTag("library-layout-grid").performClick()
        composeRule.onNodeWithTag("library-filter-toggle").performClick()
        composeRule.onNodeWithTag("library-refresh").performClick()
        composeRule.onNodeWithText("检查书架目录").fetchSemanticsNode()
        composeRule.onNodeWithText("取消").performClick()
        listOf("library", "updates", "history", "browse", "more").forEach { tab ->
            composeRule.onNodeWithTag("navigation-tab-$tab").fetchSemanticsNode()
        }

        composeRule.onNodeWithTag("navigation-tab-updates").performClick()
        composeRule.onNodeWithText("目录更新").fetchSemanticsNode()

        composeRule.onNodeWithTag("navigation-tab-history").performClick()
        composeRule.onNodeWithText("最近阅读").fetchSemanticsNode()

        composeRule.onNodeWithTag("navigation-tab-browse").performClick()
        mainList.performScrollToNode(hasTestTag("browse-section-novels"))
        captureScreenshot("browse-overview")
        composeRule.onNodeWithTag("browse-section-novels").fetchSemanticsNode()
        composeRule.onNodeWithTag("browse-section-manga").fetchSemanticsNode()
        composeRule.onNodeWithTag("browse-section-extensions").fetchSemanticsNode()
        composeRule.onNodeWithTag("browse-section-sources").fetchSemanticsNode()

        composeRule.onNodeWithTag("browse-section-extensions").performClick()
        composeRule.onNodeWithText("Mihon / Keiyoushi 扩展目录").fetchSemanticsNode()
        captureScreenshot("browse-extensions")

        composeRule.onNodeWithTag("browse-section-manga").performClick()
        mainList.performScrollToNode(hasTestTag("manga-source-selector"))
        composeRule.onNodeWithTag("manga-source-selector").fetchSemanticsNode()
        captureScreenshot("browse-manga")

        mainList.performScrollToNode(hasTestTag("browse-section-sources"))
        composeRule.onNodeWithTag("browse-section-sources").performClick()
        composeRule.onNodeWithText("社区轻小说书源目录").fetchSemanticsNode()

        composeRule.onNodeWithTag("navigation-tab-more").performClick()
        composeRule.onNodeWithText("完整备份 v1").fetchSemanticsNode()
    }

    private fun captureScreenshot(name: String) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val bitmap = composeRule.onRoot().captureToImage().asAndroidBitmap()
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "$name.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(
                MediaStore.Images.Media.RELATIVE_PATH,
                "${Environment.DIRECTORY_PICTURES}/DropSauce-QA"
            )
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("Could not create persistent QA screenshot: $name")
        try {
            val written = resolver.openOutputStream(uri)?.use { stream ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
            } ?: false
            check(written) { "Could not encode screenshot: $name.png" }
            val completed = ContentValues().apply {
                put(MediaStore.Images.Media.IS_PENDING, 0)
            }
            check(resolver.update(uri, completed, null, null) == 1) {
                "Could not finalize screenshot: $name.png"
            }
        } catch (error: Throwable) {
            resolver.delete(uri, null, null)
            throw error
        } finally {
            bitmap.recycle()
        }
        Log.i("MangaAcceptance", "SCREENSHOT_SAVED name=$name uri=$uri")
    }
}
