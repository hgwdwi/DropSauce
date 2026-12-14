package io.github.hgwdwi.tsubakireader.next

import android.util.Log
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hgwdwi.tsubakireader.next.data.ReaderDatabase
import io.github.hgwdwi.tsubakireader.next.source.GoDaNativeSourcePreset
import io.github.hgwdwi.tsubakireader.next.source.MangaAcceptanceReport
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GoDaNativeLiveTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun mainActivityRunsAndPersistsRealGoDaChapter179Acceptance() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = ReaderDatabase.get(context)
        val preset = GoDaNativeSourcePreset.record()

        composeRule.waitUntil(30_000) {
            runBlocking { database.sourceDao().getAll().any { it.id == preset.id } }
        }

        val mainList = composeRule.onNodeWithTag("main-list")
        composeRule.onNodeWithTag("navigation-tab-browse").performClick()
        mainList.performScrollToNode(hasTestTag("browse-section-manga"))
        composeRule.onNodeWithTag("browse-section-manga").performClick()

        mainList.performScrollToNode(hasTestTag("manga-source-selector"))
        composeRule.onNodeWithTag("manga-source-selector").performClick()
        composeRule.waitUntil(20_000) {
            composeRule.onAllNodesWithTag("manga-source-option-" + preset.id)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("manga-source-option-" + preset.id).performClick()

        // Full source acceptance lives in Browse > Sources, not in the manga discovery panel.
        mainList.performScrollToNode(hasTestTag("browse-section-sources"))
        composeRule.onNodeWithTag("browse-section-sources").performClick()
        mainList.performScrollToNode(hasTestTag("manga-acceptance-tools-toggle"))
        composeRule.onNodeWithTag("manga-acceptance-tools-toggle").performClick()
        mainList.performScrollToNode(hasTestTag("manga-acceptance-keyword"))
        composeRule.onNodeWithTag("manga-acceptance-keyword").performTextInput("脑洞学生会")
        mainList.performScrollToNode(hasTestTag("manga-acceptance-title"))
        composeRule.onNodeWithTag("manga-acceptance-title").performTextInput("脑洞学生会")
        mainList.performScrollToNode(hasTestTag("manga-acceptance-chapter"))
        composeRule.onNodeWithTag("manga-acceptance-chapter").performTextInput("第179话")
        mainList.performScrollToNode(hasTestTag("manga-acceptance-submit"))
        composeRule.onNodeWithTag("manga-acceptance-submit").performClick()

        composeRule.waitUntil(120_000) {
            runBlocking {
                database.sourceDao().getAll().singleOrNull { it.id == preset.id }?.let { row ->
                    row.verificationState == "MANGA_ACCEPTANCE_PASSED" ||
                        row.verificationState == "MANGA_ACCEPTANCE_FAILED"
                } == true
            }
        }
        composeRule.waitUntil(20_000) {
            composeRule.onAllNodesWithTag("manga-acceptance-report-status")
                .fetchSemanticsNodes().isNotEmpty()
        }
        mainList.performScrollToNode(hasTestTag("manga-acceptance-report-status"))
        val status = textForTag("manga-acceptance-report-status")
        assertTrue("App acceptance did not pass: " + status, status.contains("最近验收：通过"))

        val saved = runBlocking {
            database.sourceDao().getAll().single { it.id == preset.id }
        }
        assertEquals("MANGA_ACCEPTANCE_PASSED", saved.verificationState)
        assertFalse("A passing acceptance must not auto-enable a source", saved.enabled)
        val report = MangaAcceptanceReport.decode(saved.mangaAcceptanceJson)
            ?: error("App did not persist a decodable MangaAcceptanceReport")
        assertTrue(report.passed)
        assertEquals("脑洞学生会", report.title)
        assertEquals("第179话", report.chapter)
        assertEquals(3, report.pages.size)
        assertEquals(3, report.pages.map { it.sha256 }.distinct().size)

        val enableGate = runBlocking {
            val enabled = database.sourceDao().setEnabled(saved.id, true)
            database.sourceDao().setEnabled(saved.id, false)
            enabled
        }
        assertEquals("A passed native GoDa source should become eligible for explicit enable", 1, enableGate)
        val finalRecord = runBlocking { database.sourceDao().getAll().single { it.id == preset.id } }
        assertFalse(finalRecord.enabled)

        Log.i(
            "MangaAcceptance",
            "LIVE_GODA_NATIVE_PASS title=脑洞学生会 chapter=第179话 " +
                "searches=" + report.searchCount + " chapters=" + report.chapterCount +
                " pages=" + report.pages.size + " uniqueImages=" +
                report.pages.map { it.sha256 }.distinct().size +
                " verification=" + finalRecord.verificationState +
                " enableGate=PASS third_party_executed=NO"
        )
    }

    private fun textForTag(tag: String): String {
        val nodes = composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes()
        if (nodes.isEmpty()) return ""
        return nodes.joinToString(" ") { node ->
            node.config[SemanticsProperties.Text].joinToString(" ") { it.text }
        }
    }
}
