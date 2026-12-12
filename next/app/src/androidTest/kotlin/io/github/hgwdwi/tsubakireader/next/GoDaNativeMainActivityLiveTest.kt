package io.github.hgwdwi.tsubakireader.next

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hgwdwi.tsubakireader.next.data.ReaderDatabase
import io.github.hgwdwi.tsubakireader.next.reader.MangaReaderStore
import io.github.hgwdwi.tsubakireader.next.reader.MangaReadingMode
import io.github.hgwdwi.tsubakireader.next.source.GoDaNativeSourcePreset
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Exercises the built-in GoDa source through the real Compose UI and reader.
 * Live network is opt-in at the instrumentation runner; this test never enables the source
 * or runs a third-party extension APK.
 */
@RunWith(AndroidJUnit4::class)
class GoDaNativeMainActivityLiveTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun builtInGoDaSourceSearchesAndRendersRealChapter179() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = ReaderDatabase.get(context)
        val preset = GoDaNativeSourcePreset.record()
        val readerStore = MangaReaderStore(context)

        composeRule.waitUntil(30_000) {
            runBlocking { database.sourceDao().getAll().any { it.id == preset.id } }
        }
        val source = runBlocking {
            database.sourceDao().getAll().single { it.id == preset.id }
        }
        assertEquals("GODA_NATIVE_V1", source.ruleCompatibility)
        assertFalse("Built-in GoDa source must remain disabled", source.enabled)

        runBlocking {
            readerStore.saveMode(MangaReadingMode.LTR)
            readerStore.clearCache()
        }

        val mainList = composeRule.onNodeWithTag("main-list")
        composeRule.onNodeWithTag("navigation-tab-browse").performClick()
        mainList.performScrollToNode(hasTestTag("browse-section-manga"))
        composeRule.onNodeWithTag("browse-section-manga").performClick()
        mainList.performScrollToNode(hasTestTag("manga-source-selector"))
        composeRule.waitUntil(20_000) {
            runCatching {
                composeRule.onNodeWithTag("manga-source-selector").fetchSemanticsNode()
                true
            }.getOrDefault(false)
        }
        composeRule.onNodeWithTag("manga-source-selector").performClick()
        composeRule.waitUntil(20_000) {
            composeRule.onAllNodesWithTag("manga-source-option-${source.id}")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("manga-source-option-${source.id}").performClick()

        mainList.performScrollToNode(hasTestTag("manga-search-query"))
        composeRule.onNodeWithTag("manga-search-query").performTextInput("脑洞学生会")
        mainList.performScrollToNode(hasTestTag("manga-search-submit"))
        composeRule.onNodeWithTag("manga-search-submit").performClick()
        composeRule.waitUntil(60_000) {
            textForTag("manga-status-message").contains("搜索完成")
        }
        assertTrue(
            "GoDa live search did not return the exact title: " + textForTag("manga-status-message"),
            textForTag("manga-status-message").contains("找到")
        )

        val resultTag = "manga-result-open-脑洞学生会"
        mainList.performScrollToNode(hasTestTag(resultTag))
        composeRule.onNodeWithTag(resultTag).performClick()
        composeRule.waitUntil(60_000) {
            textForTag("manga-status-message").contains("章节加载完成")
        }
        val chapterCount = Regex("""章节加载完成，共 (\\d+) 章""")
            .find(textForTag("manga-status-message"))?.groupValues?.get(1)?.toIntOrNull()
            ?: error("GoDa chapter count was not reported: " + textForTag("manga-status-message"))
        assertTrue("Chapter 179 must be present in the GoDa TOC", chapterCount >= 179)

        val chapterTag = "manga-chapter-open-第179话"
        mainList.performScrollToNode(hasTestTag(chapterTag))
        composeRule.onNodeWithTag(chapterTag).performClick()

        // Reader readiness requires the first real CDN image to be fetched, inspected and decoded.
        composeRule.waitUntil(60_000) {
            composeRule.onAllNodesWithContentDescription("第 1 页")
                .fetchSemanticsNodes().isNotEmpty()
        }
        val firstCounter = readerCounter()
        val totalPages = Regex("""1\s*/\s*(\d+)""")
            .find(firstCounter)?.groupValues?.get(1)?.toIntOrNull()
            ?: error("Unexpected GoDa reader page counter: " + firstCounter)
        assertTrue("Chapter 179 must contain at least three pages", totalPages >= 3)

        composeRule.onNodeWithText("下一页").performScrollTo().performClick()
        waitForReaderPage(2, totalPages)
        composeRule.onNodeWithText("下一页").performClick()
        waitForReaderPage(3, totalPages)

        // Reading must not auto-enable the built-in source or run an extension APK.
        val stillDisabled = runBlocking {
            database.sourceDao().getAll().single { it.id == preset.id }.enabled
        }
        assertFalse("Reading must not auto-enable the GoDa source", stillDisabled)

        runBlocking {
            database.libraryDao().getAllOnce()
                .filter { it.sourceId == preset.id && it.title == "脑洞学生会" }
                .forEach { database.libraryDao().delete(it.id) }
            readerStore.saveMode(MangaReadingMode.VERTICAL)
            readerStore.clearCache()
        }
    }

    private fun textForTag(tag: String): String {
        val nodes = composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes()
        if (nodes.isEmpty()) return ""
        return nodes.joinToString(" ") { node ->
            node.config[SemanticsProperties.Text].joinToString(" ") { it.text }
        }
    }

    private fun readerCounter(): String =
        composeRule.onNodeWithTag("manga-reader-page-counter")
            .fetchSemanticsNode()
            .config[SemanticsProperties.Text]
            .joinToString(" ") { it.text }

    private fun waitForReaderPage(page: Int, total: Int) {
        composeRule.waitUntil(60_000) {
            composeRule.onAllNodesWithContentDescription("第 $page 页")
                .fetchSemanticsNodes().isNotEmpty() &&
                runCatching {
                    Regex("""$page\s*/\s*$total""").containsMatchIn(readerCounter())
                }.getOrDefault(false)
        }
    }
}
