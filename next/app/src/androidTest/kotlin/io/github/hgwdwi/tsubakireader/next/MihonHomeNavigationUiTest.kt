package io.github.hgwdwi.tsubakireader.next

import android.graphics.Bitmap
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
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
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
        // A missing source must not prevent management of a saved library record.
        val dao = io.github.hgwdwi.tsubakireader.next.data.ReaderDatabase.get(
            InstrumentationRegistry.getInstrumentation().targetContext
        ).libraryDao()
        val fixture = io.github.hgwdwi.tsubakireader.next.data.LibraryWork.create(
            "MANGA", "library-grid-action-fixture", "Fixture",
            "https://library-action.example/work", "封面管理测试", null
        ).copy(favorite = true)
        kotlinx.coroutines.runBlocking { dao.insert(fixture) }
        try {
            val cardTag = "library-grid-card-${fixture.id}"
            composeRule.waitUntil(20_000) {
                composeRule.onAllNodesWithTag(cardTag).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag(cardTag).performTouchInput { longClick() }
            composeRule.onNodeWithText("分类").performClick()
            composeRule.onNode(hasSetTextAction()).performTextReplacement("测试分类")
            composeRule.onNodeWithText("保存").performClick()
            composeRule.waitUntil(10_000) {
                kotlinx.coroutines.runBlocking { dao.get(fixture.id)?.category == "测试分类" }
            }
            composeRule.onNodeWithTag("library-grid-menu-${fixture.id}", useUnmergedTree = true).performClick()
            composeRule.onNodeWithText("取消收藏").performClick()
            composeRule.waitUntil(10_000) {
                kotlinx.coroutines.runBlocking { dao.get(fixture.id)?.favorite == false }
            }
            composeRule.onNodeWithTag(cardTag).performTouchInput { longClick() }
            composeRule.onNodeWithText("移除").performClick()
            composeRule.onNodeWithText("移除书架记录？").fetchSemanticsNode()
            composeRule.onNodeWithText("取消").performClick()
            assertTrue(kotlinx.coroutines.runBlocking { dao.get(fixture.id) != null })
        } finally {
            kotlinx.coroutines.runBlocking { dao.delete(fixture.id) }
        }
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
        composeRule.onNodeWithText("Mihon 漫画扩展").fetchSemanticsNode()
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
        val directory = File(context.filesDir, "qa-screenshots")
        check(directory.exists() || directory.mkdirs()) {
            "Could not create screenshot directory: ${directory.absolutePath}"
        }
        val output = File(directory, "$name.png")
        val bitmap = composeRule.onRoot().captureToImage().asAndroidBitmap()
        val pngBytes = try {
            ByteArrayOutputStream().use { buffer ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, buffer)) {
                    "Could not encode screenshot: ${output.name}"
                }
                buffer.toByteArray()
            }
        } finally {
            bitmap.recycle()
        }
        FileOutputStream(output).use { it.write(pngBytes) }

        // CI pulls screenshots from logcat because run-as may no longer see the app package
        // after instrumentation finishes and Gradle reinstalls the APK for the next test class.
        val chunks = android.util.Base64.encodeToString(pngBytes, android.util.Base64.NO_WRAP)
            .chunked(1800)
        chunks.forEachIndexed { index, chunk ->
            Log.i(
                "MangaAcceptance",
                "SCREENSHOT_CHUNK name=$name part=${index + 1}/${chunks.size} data=$chunk"
            )
        }
        Log.i(
            "MangaAcceptance",
            "SCREENSHOT_SAVED name=$name bytes=${pngBytes.size} chunks=${chunks.size}"
        )
    }
}
