package io.github.hgwdwi.tsubakireader.next

import android.util.Log
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hgwdwi.tsubakireader.next.data.ReaderDatabase
import io.github.hgwdwi.tsubakireader.next.source.CopyApiNativeMangaSourceEngine
import io.github.hgwdwi.tsubakireader.next.source.MangaBrowseRequest
import io.github.hgwdwi.tsubakireader.next.source.MangaDiscoveryMode
import io.github.hgwdwi.tsubakireader.next.source.NativeCopyApiMangaSourcePresets
import io.github.hgwdwi.tsubakireader.next.source.SourceDescriptor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Exercises MainActivity's actual source-to-engine routing against the live
 * built-in Copy Manga and ReLa Manga source records. Sources remain disabled.
 */
@RunWith(AndroidJUnit4::class)
class NativeMangaMainActivityLiveTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun builtInCopyAndRelaSourcesSearchThroughMainActivityNativeRouting() {
        assumeTrue(
            "Live network explicitly enabled",
            InstrumentationRegistry.getArguments().getString("liveNetwork") == "true"
        )
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = ReaderDatabase.get(context)
        val expected = NativeCopyApiMangaSourcePresets.records()
        composeRule.waitUntil(30_000) {
            runBlocking {
                val ids = database.sourceDao().getAll().map { it.id }.toSet()
                expected.all { it.id in ids }
            }
        }

        composeRule.onNodeWithTag("navigation-tab-browse").performClick()
        val mainList = composeRule.onNodeWithTag("main-list")
        mainList.performScrollToNode(hasTestTag("browse-section-manga"))
        composeRule.onNodeWithTag("browse-section-manga").performClick()

        val engine = CopyApiNativeMangaSourceEngine()
        expected.forEach { source ->
            val descriptor = SourceDescriptor(
                id = source.id,
                name = source.name,
                baseUrl = source.sourceUrl,
                rawConfiguration = source.rawJson,
                enabled = source.enabled
            )
            val keyword = runBlocking {
                engine.browsePage(
                    descriptor,
                    MangaBrowseRequest(mode = MangaDiscoveryMode.POPULAR, page = 1)
                ).hits.firstOrNull()?.title
            } ?: error("No popular titles available for " + source.name)

            mainList.performScrollToNode(hasTestTag("manga-source-selector"))
            composeRule.onNodeWithTag("manga-source-selector").performClick()
            composeRule.waitUntil(15_000) {
                composeRule.onAllNodesWithTag("manga-source-option-" + source.id)
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("manga-source-option-" + source.id).performClick()

            mainList.performScrollToNode(hasTestTag("manga-search-query"))
            val queryNodes = composeRule.onAllNodesWithTag("manga-search-query").fetchSemanticsNodes()
            assertTrue("Manga search field is not visible for " + source.name, queryNodes.isNotEmpty())
            composeRule.onNodeWithTag("manga-search-query").performTextClearance()
            composeRule.onNodeWithTag("manga-search-query").performTextInput(keyword)
            mainList.performScrollToNode(hasTestTag("manga-search-submit"))
            composeRule.onNodeWithTag("manga-search-submit").performClick()
            composeRule.waitUntil(15_000) {
                composeRule.onAllNodesWithTag("manga-status-message").fetchSemanticsNodes().isNotEmpty()
            }
            mainList.performScrollToNode(hasTestTag("manga-status-message"))
            fun mangaStatusText(): String = composeRule
                .onAllNodesWithTag("manga-status-message")
                .fetchSemanticsNodes()
                .joinToString(" ") { node ->
                    node.config[SemanticsProperties.Text].joinToString(" ") { it.text }
                }
            composeRule.waitUntil(45_000) {
                val status = mangaStatusText()
                status.isNotBlank() && status != "正在搜索漫画……"
            }
            val completedStatus = mangaStatusText()
            assertTrue(
                "Search did not complete successfully for " + source.name + ": " + completedStatus,
                completedStatus.contains("搜索完成")
            )

            val resultCardTag = "manga-result-" + keyword
            mainList.performScrollToNode(hasTestTag(resultCardTag))
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithTag(resultCardTag).fetchSemanticsNodes().isNotEmpty()
            }
            val resultCount = composeRule.onAllNodesWithTag(resultCardTag).fetchSemanticsNodes().size
            Log.i(
                "MangaAcceptance",
                "MAIN_ACTIVITY_NATIVE_ROUTE_PASS source=" + source.name +
                    " resultCards=" + resultCount +
                    " keywordLength=" + keyword.length +
                    " disabled=" + !source.enabled
            )
        }
        Log.i("MangaAcceptance", "MAIN_ACTIVITY_COPY_RELA_ROUTING_PASS count=2")
    }
}
