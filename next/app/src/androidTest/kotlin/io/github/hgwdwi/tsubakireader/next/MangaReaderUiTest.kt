package io.github.hgwdwi.tsubakireader.next

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hgwdwi.tsubakireader.next.reader.MangaReaderScreen
import io.github.hgwdwi.tsubakireader.next.reader.MangaReaderSession
import io.github.hgwdwi.tsubakireader.next.reader.MangaReaderStore
import io.github.hgwdwi.tsubakireader.next.reader.MangaReadingMode
import io.github.hgwdwi.tsubakireader.next.source.MangaChapter
import io.github.hgwdwi.tsubakireader.next.source.MangaDetail
import io.github.hgwdwi.tsubakireader.next.source.MangaPageRef
import io.github.hgwdwi.tsubakireader.next.source.MangaSearchHit
import io.github.hgwdwi.tsubakireader.next.source.MangaSearchRequest
import io.github.hgwdwi.tsubakireader.next.source.MangaSourceEngine
import io.github.hgwdwi.tsubakireader.next.source.SourceDescriptor
import io.github.hgwdwi.tsubakireader.next.source.SourceTestReport
import java.io.ByteArrayOutputStream
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MangaReaderUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun readerRendersPagesNavigatesAndSwitchesChapter() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = MangaReaderStore(context)
        runBlocking {
            store.clearCache()
            store.saveMode(MangaReadingMode.VERTICAL)
        }

        val images = mapOf(
            0 to png(Color.RED),
            1 to png(Color.GREEN),
            2 to png(Color.BLUE),
        )
        val engine = ReaderFixtureEngine(images)
        val source = SourceDescriptor(
            id = "reader-ui-fixture",
            name = "UI fixture",
            baseUrl = "https://reader-ui.example/",
            rawConfiguration = "{}",
            enabled = false,
        )
        val chapters = listOf(
            MangaChapter("第一话", "https://reader-ui.example/chapter/1", 0),
            MangaChapter("第二话", "https://reader-ui.example/chapter/2", 1),
        )
        val session = MangaReaderSession(
            source = source,
            revision = "ui-test-v1",
            engine = engine,
            bookTitle = "测试漫画",
            bookKey = "https://reader-ui.example/comic",
            chapters = chapters,
            chapterIndex = 0,
            pages = engine.pagesFor(chapters[0]),
        )
        val progress = CopyOnWriteArrayList<Pair<String, Int>>()

        try {
            composeRule.setContent {
                MaterialTheme {
                    MangaReaderScreen(
                        initialSession = session,
                        onClose = {},
                        onProgress = { current, page -> progress += current.chapter.title to page },
                    )
                }
            }

            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithContentDescription("第 1 页")
                    .fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue(composeRule.onAllNodesWithText("测试漫画").fetchSemanticsNodes().isNotEmpty())
            assertTrue(composeRule.onAllNodesWithText("第一话").fetchSemanticsNodes().isNotEmpty())

            // Switch from the default vertical strip to paged reading and advance twice.
            composeRule.onNodeWithText("横向从左到右").performClick()
            composeRule.onNodeWithText("下一页").performClick()
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithContentDescription("第 2 页")
                    .fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithText("2 / 3").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("下一页").performClick()
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithContentDescription("第 3 页")
                    .fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithText("3 / 3").fetchSemanticsNodes().isNotEmpty()
            }

            // Move to the next chapter; the reader must reload its page references and reset to page 1.
            composeRule.onNodeWithText("后一列表章").performClick()
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithText("第二话").fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithContentDescription("第 1 页")
                        .fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue("Next chapter page references were not requested", engine.loadedChapters.contains("第二话"))
            composeRule.waitUntil(5_000) {
                progress.any { (chapter, page) -> chapter == "第一话" && page >= 1 }
            }
        } finally {
            // Let reader effects finish before clearing their shared on-disk cache.
            composeRule.waitForIdle()
            runBlocking {
                store.saveMode(MangaReadingMode.VERTICAL)
                store.clearCache()
            }
        }
    }


    @Test
    fun readerSupportsRtlPageJumpAndZoomReset() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = MangaReaderStore(context)
        runBlocking {
            store.clearCache()
            store.saveMode(MangaReadingMode.VERTICAL)
        }

        val engine = ReaderFixtureEngine(
            mapOf(
                0 to png(Color.RED),
                1 to png(Color.GREEN),
                2 to png(Color.BLUE),
            )
        )
        val source = SourceDescriptor(
            id = "reader-rtl-jump-zoom-fixture",
            name = "RTL / jump / zoom fixture",
            baseUrl = "https://reader-rtl.example/",
            rawConfiguration = "{}",
            enabled = false,
        )
        val chapter = MangaChapter("唯一章节", "https://reader-rtl.example/chapter/1", 0)
        val session = MangaReaderSession(
            source = source,
            revision = "rtl-jump-zoom-v1",
            engine = engine,
            bookTitle = "阅读器交互回归",
            bookKey = "https://reader-rtl.example/comic",
            chapters = listOf(chapter),
            chapterIndex = 0,
            pages = engine.pagesFor(chapter),
        )

        try {
            composeRule.setContent {
                MaterialTheme {
                    MangaReaderScreen(
                        initialSession = session,
                        onClose = {},
                    )
                }
            }

            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithContentDescription("第 1 页")
                    .fetchSemanticsNodes().isNotEmpty()
            }

            // Enter paged reading and jump directly to the last page.
            composeRule.onNodeWithText("横向从左到右").performClick()
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithText("缩放 1×").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("1 / 3").performClick()
            composeRule.onNode(hasSetTextAction()).performTextClearance()
            composeRule.onNode(hasSetTextAction()).performTextInput("3")
            composeRule.onNodeWithText("跳转").performClick()
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithContentDescription("第 3 页")
                    .fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithText("3 / 3").fetchSemanticsNodes().isNotEmpty()
            }

            // Zoom is bounded to 1x–3x and resets to 1x after page navigation.
            composeRule.onNodeWithText("上一页").performClick()
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithContentDescription("第 2 页")
                    .fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithText("2 / 3").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("缩放 1×").performClick()
            composeRule.onNodeWithText("缩放 2×").performClick()
            composeRule.onNodeWithText("缩放 3×").performClick()
            composeRule.onNodeWithText("缩放 1×").performClick()
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithText("缩放 2×").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("下一页").performClick()
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithContentDescription("第 3 页")
                    .fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithText("3 / 3").fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithText("缩放 1×").fetchSemanticsNodes().isNotEmpty()
            }

            // RTL mode is persisted and keeps the logical page index stable.
            composeRule.onNodeWithText("横向从右到左").performClick()
            composeRule.onNodeWithText("横向从右到左").assertIsNotEnabled()
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithContentDescription("第 3 页")
                    .fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithText("3 / 3").fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals(MangaReadingMode.RTL, store.mode())

            composeRule.onNodeWithText("上一页").performClick()
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithContentDescription("第 2 页")
                    .fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithText("2 / 3").fetchSemanticsNodes().isNotEmpty()
            }
        } finally {
            composeRule.waitForIdle()
            runBlocking {
                store.saveMode(MangaReadingMode.VERTICAL)
                store.clearCache()
            }
        }
    }

    private fun png(color: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(240, 320, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(color)
        return ByteArrayOutputStream().use { output ->
            try {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
                output.toByteArray()
            } finally {
                bitmap.recycle()
            }
        }
    }

    private class ReaderFixtureEngine(
        private val images: Map<Int, ByteArray>,
    ) : MangaSourceEngine {
        override val engineId: String = "reader-ui-fixture"
        val loadedChapters = CopyOnWriteArrayList<String>()

        fun pagesFor(chapter: MangaChapter) = (0..2).map { index ->
            MangaPageRef(index, "${chapter.url}/page-${index + 1}.png")
        }

        override suspend fun test(source: SourceDescriptor): SourceTestReport = error("unused")
        override suspend fun search(source: SourceDescriptor, request: MangaSearchRequest): List<MangaSearchHit> = error("unused")
        override suspend fun loadDetail(source: SourceDescriptor, detailUrl: String): MangaDetail = error("unused")
        override suspend fun loadChapters(source: SourceDescriptor, detail: MangaDetail): List<MangaChapter> = error("unused")
        override suspend fun loadPages(source: SourceDescriptor, chapter: MangaChapter): List<MangaPageRef> {
            loadedChapters += chapter.title
            return pagesFor(chapter)
        }

        override suspend fun fetchImage(source: SourceDescriptor, page: MangaPageRef): ByteArray {
            val index = page.imageUrl.substringAfterLast("page-").substringBefore(".png").toInt() - 1
            return images.getValue(index)
        }
    }
}
