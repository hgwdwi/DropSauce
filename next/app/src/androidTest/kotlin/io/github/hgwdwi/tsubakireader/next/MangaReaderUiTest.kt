package io.github.hgwdwi.tsubakireader.next

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hgwdwi.tsubakireader.next.reader.MangaOfflineChapterStore
import io.github.hgwdwi.tsubakireader.next.reader.ReaderBitmapLease
import io.github.hgwdwi.tsubakireader.next.reader.ReaderBitmapLeaseEffect
import io.github.hgwdwi.tsubakireader.next.reader.MangaReaderScreen
import io.github.hgwdwi.tsubakireader.next.reader.MangaReaderSession
import io.github.hgwdwi.tsubakireader.next.reader.MangaReaderStore
import io.github.hgwdwi.tsubakireader.next.reader.MangaReadingMode
import io.github.hgwdwi.tsubakireader.next.reader.OfflineOnlyMangaSourceEngine
import io.github.hgwdwi.tsubakireader.next.source.MangaChapter
import io.github.hgwdwi.tsubakireader.next.source.MangaDetail
import io.github.hgwdwi.tsubakireader.next.source.MangaPageRef
import io.github.hgwdwi.tsubakireader.next.source.MangaImageDecoder
import io.github.hgwdwi.tsubakireader.next.source.MangaSearchHit
import io.github.hgwdwi.tsubakireader.next.source.MangaSearchRequest
import io.github.hgwdwi.tsubakireader.next.source.MangaSourceEngine
import io.github.hgwdwi.tsubakireader.next.source.SourceDescriptor
import io.github.hgwdwi.tsubakireader.next.source.SourceTestReport
import java.io.ByteArrayOutputStream
import java.io.File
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
    fun readerBitmapLeaseIsReleasedWhenPageLeavesComposition() {
        val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        val lease = ReaderBitmapLease(bitmap)
        val showPage = mutableStateOf(true)

        composeRule.setContent {
            if (showPage.value) ReaderBitmapLeaseEffect(lease)
        }
        composeRule.waitForIdle()
        assertTrue("The page bitmap must remain live while composed", !bitmap.isRecycled)

        composeRule.runOnIdle { showPage.value = false }
        composeRule.waitForIdle()
        assertTrue("Leaving composition must deterministically recycle the bitmap", bitmap.isRecycled)
    }

    @Test
    fun verticalReaderUsesLazyRegionTilesForTallWebtoonImages() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = MangaReaderStore(context)
        runBlocking {
            store.clearCache()
            store.saveMode(MangaReadingMode.VERTICAL)
        }

        val tallImage = png(900, 10_000, Color.CYAN)
        val info = MangaImageDecoder.inspect(tallImage)
        assertTrue("The fixture must exercise the tiled reader path", info.requiresTiling)
        val showReader = mutableStateOf(true)
        val engine = ReaderFixtureEngine(mapOf(0 to tallImage), pageCount = 1)
        val source = SourceDescriptor(
            id = "reader-tiled-ui-fixture",
            name = "Reader tiled UI fixture",
            baseUrl = "https://reader-tiled-ui.example/",
            rawConfiguration = "{}",
            enabled = false,
        )
        val chapter = MangaChapter("长图测试", "https://reader-tiled-ui.example/chapter/1", 0)
        val session = MangaReaderSession(
            source = source,
            revision = "tiled-ui-v1",
            engine = engine,
            bookTitle = "长图分块测试漫画",
            bookKey = "https://reader-tiled-ui.example/comic",
            chapters = listOf(chapter),
            chapterIndex = 0,
            pages = engine.pagesFor(chapter),
        )

        try {
            composeRule.setContent {
                if (showReader.value) {
                    MaterialTheme {
                        MangaReaderScreen(initialSession = session, onClose = {})
                    }
                }
            }
            val firstTile = "第 1 页 · 图块 1/${info.tileCount}"
            val lastTile = "第 1 页 · 图块 ${info.tileCount}/${info.tileCount}"
            composeRule.waitUntil(15_000) {
                composeRule.onAllNodesWithContentDescription(firstTile)
                    .fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue("The full-page image must not be rendered alongside the tiles",
                composeRule.onAllNodesWithContentDescription("第 1 页")
                    .fetchSemanticsNodes().isEmpty())

            composeRule.onNodeWithTag("webtoon-tile-list")
                .performScrollToIndex(info.tileCount - 1)
            composeRule.waitUntil(15_000) {
                composeRule.onAllNodesWithContentDescription(lastTile)
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.waitUntil(5_000) {
                store.restoreTileScrollPosition(session.cacheKey(0), info.geometryKey, info.tileCount).first == info.tileCount - 1
            }
            composeRule.runOnIdle { showReader.value = false }
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag("webtoon-tile-list").fetchSemanticsNodes().isEmpty()
            }
            composeRule.runOnIdle { showReader.value = true }
            composeRule.waitUntil(15_000) {
                composeRule.onAllNodesWithContentDescription(lastTile)
                    .fetchSemanticsNodes().isNotEmpty()
            }
        } finally {
            composeRule.waitForIdle()
            runBlocking {
                store.saveMode(MangaReadingMode.VERTICAL)
                store.clearCache()
            }
        }
    }

    @Test
    fun webtoonTileListHandsOffFurtherScrollToTheNextMangaPage() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = MangaReaderStore(context)
        runBlocking {
            store.clearCache()
            store.saveMode(MangaReadingMode.WEBTOON)
        }

        val tallImage = png(1000, 9000, Color.CYAN)
        val nextImage = png(Color.YELLOW)
        val info = MangaImageDecoder.inspect(tallImage)
        assertTrue(info.requiresTiling)
        val engine = ReaderFixtureEngine(mapOf(0 to tallImage, 1 to nextImage), pageCount = 2)
        val source = SourceDescriptor(
            id = "reader-tile-handoff-fixture",
            name = "Reader tile handoff fixture",
            baseUrl = "https://reader-tile-handoff.example/",
            rawConfiguration = "{}",
            enabled = false,
        )
        val chapter = MangaChapter("长图测试", "https://reader-tile-handoff.example/chapter/1", 0)
        val session = MangaReaderSession(
            source = source,
            revision = "tile-handoff-v1",
            engine = engine,
            bookTitle = "长图滚动交接测试",
            bookKey = "https://reader-tile-handoff.example/comic",
            chapters = listOf(chapter),
            chapterIndex = 0,
            pages = engine.pagesFor(chapter),
        )

        try {
            composeRule.setContent {
                MaterialTheme {
                    MangaReaderScreen(initialSession = session, onClose = {})
                }
            }
            val firstTile = "长图测试 · 第 1 页 · 图块 1/${info.tileCount}"
            val lastTile = "长图测试 · 第 1 页 · 图块 ${info.tileCount}/${info.tileCount}"
            val secondPage = "长图测试 · 第 2 页"
            composeRule.waitUntil(15_000) {
                composeRule.onAllNodesWithContentDescription(firstTile)
                    .fetchSemanticsNodes().isNotEmpty()
            }
            val outerContinuousList = composeRule.onNodeWithTag("webtoon-continuous-list")
            fun verticalScrollRange(tag: String): Pair<Float, Float>? = runCatching {
                val node = composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().singleOrNull()
                    ?: return@runCatching null
                val config = node.config
                if (!config.contains(SemanticsProperties.VerticalScrollAxisRange)) {
                    return@runCatching null
                }
                config[SemanticsProperties.VerticalScrollAxisRange].let { range ->
                    range.value() to range.maxValue()
                }
            }.getOrNull()

            val outerRangeBefore = verticalScrollRange("webtoon-continuous-list")?.first
                ?: error("The outer continuous reader must expose its vertical scroll range")
            // Wait for the final decoded tile before driving the actual nested-scroll
            // handoff. A fast fling may otherwise detach the tile list before the
            // asynchronous bitmap has produced a content-description node.
            composeRule.onNodeWithTag("webtoon-tile-list")
                .performScrollToIndex(info.tileCount - 1)
            composeRule.waitUntil(15_000) {
                composeRule.onAllNodesWithContentDescription(lastTile)
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithContentDescription(lastTile).assertIsDisplayed()
            val outerAfterPositioning = verticalScrollRange("webtoon-continuous-list")?.first
                ?: error("The outer continuous reader disappeared during inner positioning")
            assertTrue("Positioning the inner tile list must not move the outer list",
                kotlin.math.abs(outerAfterPositioning - outerRangeBefore) <= 1f)
            var innerValueBeforeHandoff = 0f
            var innerMaxBeforeHandoff = 0f
            var lastTileObserved = true
            var outerHandoffObserved = false

            // A single swipe can finish the inner list and hand its remaining delta
            // to the outer list. That can remove the inner node from composition, so
            // re-read semantics after each gesture and stop as soon as the parent moves.
            for (step in 0 until 12) {
                val innerRange = verticalScrollRange("webtoon-tile-list") ?: break
                innerValueBeforeHandoff = innerRange.first
                innerMaxBeforeHandoff = innerRange.second
                lastTileObserved = lastTileObserved ||
                    composeRule.onAllNodesWithContentDescription(lastTile)
                        .fetchSemanticsNodes().isNotEmpty()
                if (innerRange.first >= innerRange.second - 1f) break

                val gesture = runCatching {
                    composeRule.onNodeWithTag("webtoon-tile-list").performTouchInput { swipeUp() }
                }
                composeRule.waitForIdle()

                val innerAfterGesture = verticalScrollRange("webtoon-tile-list")
                if (innerAfterGesture != null) {
                    innerValueBeforeHandoff = innerAfterGesture.first
                    innerMaxBeforeHandoff = innerAfterGesture.second
                    lastTileObserved = lastTileObserved ||
                        composeRule.onAllNodesWithContentDescription(lastTile)
                            .fetchSemanticsNodes().isNotEmpty()
                }

                val outerAfterGesture = verticalScrollRange("webtoon-continuous-list")?.first
                if (outerAfterGesture != null && outerAfterGesture > outerRangeBefore + 1f) {
                    outerHandoffObserved = true
                    break
                }
                if (gesture.isFailure || innerAfterGesture == null) break
            }

            // If the inner list reached its boundary without handing off any delta,
            // one final real gesture must move the outer continuous reader.
            if (!outerHandoffObserved) {
                val innerRange = verticalScrollRange("webtoon-tile-list")
                assertTrue(
                    "Inner tile list must reach its lower boundary before handoff; range=$innerRange",
                    innerRange != null && innerRange.first >= innerRange.second - 1f,
                )
                val gesture = runCatching {
                    composeRule.onNodeWithTag("webtoon-tile-list").performTouchInput { swipeUp() }
                }
                composeRule.waitForIdle()
                val outerAfter = verticalScrollRange("webtoon-continuous-list")?.first
                    ?: outerRangeBefore
                outerHandoffObserved = outerAfter > outerRangeBefore + 1f
                assertTrue(
                    "The handoff gesture must be accepted or detach the inner list after parent scroll",
                    gesture.isSuccess || outerHandoffObserved,
                )
            }

            val remainingInnerScroll = innerMaxBeforeHandoff - innerValueBeforeHandoff
            val handoffTolerance = (innerMaxBeforeHandoff * 0.08f).coerceAtLeast(1f)
            assertTrue(
                "Inner tile list must be near its lower boundary before handoff: " +
                    "value=$innerValueBeforeHandoff max=$innerMaxBeforeHandoff",
                remainingInnerScroll <= handoffTolerance,
            )
            assertTrue("The outer continuous reader must consume the handed-off swipe", outerHandoffObserved)
            assertTrue(
                "The final inner tile must have been composed before handoff",
                lastTileObserved ||
                    composeRule.onAllNodesWithContentDescription(lastTile)
                        .fetchSemanticsNodes().isNotEmpty(),
            )
            composeRule.onNodeWithContentDescription(secondPage).assertIsDisplayed()
        } finally {
            composeRule.waitForIdle()
            runBlocking {
                store.saveMode(MangaReadingMode.VERTICAL)
                store.clearCache()
            }
        }
    }

    @Test
    fun readerRendersPagesNavigatesAndSwitchesChapter() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = MangaReaderStore(context)
        runBlocking {
            store.clearCache()
            store.saveMode(MangaReadingMode.VERTICAL)
            store.saveSideTapEnabled(true)
            store.saveShowQuickModes(true)
            store.saveReaderBackground(io.github.hgwdwi.tsubakireader.next.reader.MangaReaderBackground.BLACK)
            store.saveCustomBrightnessEnabled(false)
            store.saveReaderImageFit(io.github.hgwdwi.tsubakireader.next.reader.MangaReaderImageFit.SCREEN)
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
            // A center tap toggles the controls, but a swipe must still turn pages.
            val readerContent = composeRule.onNodeWithTag("manga-reader-content")
            readerContent.performTouchInput { click(center) }
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithTag("manga-reader-page-counter").fetchSemanticsNodes().isEmpty() &&
                    composeRule.onAllNodesWithText("显示工具栏").fetchSemanticsNodes().isNotEmpty()
            }
            readerContent.performTouchInput { swipeLeft() }
            composeRule.waitUntil(10_000) {
                store.restore(session) == 2 &&
                    composeRule.onAllNodesWithContentDescription("第 3 页")
                        .fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue("A swipe must not reveal the reader toolbar",
                composeRule.onAllNodesWithTag("manga-reader-page-counter").fetchSemanticsNodes().isEmpty())
            readerContent.performTouchInput { click(center) }
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithText("3 / 3").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithContentDescription("隐藏工具栏").performClick()
            composeRule.onNodeWithText("显示工具栏").performClick()
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithText("3 / 3").fetchSemanticsNodes().isNotEmpty()
            }

            // Tap navigation is available only when the controls are hidden.
            readerContent.performTouchInput { click(center) }
            readerContent.performTouchInput { click(androidx.compose.ui.geometry.Offset(center.x * 0.2f, center.y)) }
            composeRule.waitUntil(10_000) { store.restore(session) == 1 }
            readerContent.performTouchInput { click(androidx.compose.ui.geometry.Offset(center.x * 1.8f, center.y)) }
            composeRule.waitUntil(10_000) { store.restore(session) == 2 }
            readerContent.performTouchInput { click(center) }
            composeRule.onNodeWithText("横向从右到左").performScrollTo().performClick()
            readerContent.performTouchInput { click(center) }
            readerContent.performTouchInput { click(androidx.compose.ui.geometry.Offset(center.x * 1.8f, center.y)) }
            composeRule.waitUntil(10_000) { store.restore(session) == 1 }
            readerContent.performTouchInput { click(androidx.compose.ui.geometry.Offset(center.x * 0.2f, center.y)) }
            composeRule.waitUntil(10_000) { store.restore(session) == 2 }
            readerContent.performTouchInput { click(center) }
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithText("3 / 3").fetchSemanticsNodes().isNotEmpty()
            }

            // Compact controls and tap navigation are independently configurable.
            composeRule.onNodeWithContentDescription("阅读设置").performClick()
            composeRule.onNodeWithTag("reader-side-tap-switch").performScrollTo().performClick()
            composeRule.onNodeWithTag("reader-quick-modes-switch").performScrollTo().performClick()
            composeRule.onNodeWithText("完成").performScrollTo().performClick()
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithTag("reader-quick-mode-row").fetchSemanticsNodes().isEmpty()
            }
            assertTrue(!MangaReaderStore(context).sideTapEnabled())
            assertTrue(!MangaReaderStore(context).showQuickModes())
            composeRule.onNodeWithTag("reader-compact-navigation").assertIsDisplayed()
            composeRule.onNodeWithContentDescription("上一页").performClick()
            composeRule.waitUntil(10_000) {
                store.restore(session) == 1 &&
                    composeRule.onAllNodesWithText("2 / 3").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithContentDescription("下一页").performClick()
            composeRule.waitUntil(10_000) {
                store.restore(session) == 2 &&
                    composeRule.onAllNodesWithText("3 / 3").fetchSemanticsNodes().isNotEmpty()
            }

            // Tap within the actual track, not the slider's outer touch padding.
            composeRule.onNodeWithTag("manga-reader-page-slider").performTouchInput { click(center) }
            composeRule.waitUntil(10_000) {
                store.restore(session) == 1 &&
                    composeRule.onAllNodesWithText("2 / 3").fetchSemanticsNodes().isNotEmpty()
            }
            // The accessible progress action must also commit a logical page.
            composeRule.onNodeWithTag("manga-reader-page-slider")
                .performSemanticsAction(SemanticsActions.SetProgress) { it(0f) }
            composeRule.waitUntil(10_000) {
                store.restore(session) == 0 &&
                    composeRule.onAllNodesWithText("1 / 3").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("manga-reader-page-slider")
                .performSemanticsAction(SemanticsActions.SetProgress) { it(2f) }
            composeRule.waitUntil(10_000) {
                store.restore(session) == 2 &&
                    composeRule.onAllNodesWithText("3 / 3").fetchSemanticsNodes().isNotEmpty()
            }

            composeRule.onNodeWithContentDescription("阅读设置").performClick()
            composeRule.onNodeWithText("模式 · 横向从左到右").performScrollTo().performClick()
            composeRule.onNodeWithText("完成").performScrollTo().performClick()
            composeRule.waitUntil(10_000) {
                store.mode() == MangaReadingMode.LTR &&
                    composeRule.onAllNodesWithText("3 / 3").fetchSemanticsNodes().isNotEmpty()
            }
            // Reopen to confirm that disabling the quick row does not remove access to settings.
            composeRule.onNodeWithContentDescription("阅读设置").performClick()
            composeRule.onNodeWithTag("reader-side-tap-switch").performScrollTo().performClick()
            composeRule.onNodeWithTag("reader-quick-modes-switch").performScrollTo().performClick()
            composeRule.onNodeWithText("完成").performScrollTo().performClick()
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithTag("reader-quick-mode-row").fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue(MangaReaderStore(context).sideTapEnabled())
            assertTrue(MangaReaderStore(context).showQuickModes())

            // Appearance choices persist independently of reading mode and page.
            composeRule.onNodeWithContentDescription("阅读设置").performClick()
            composeRule.onNodeWithTag("reader-background-white").performScrollTo().performClick()
            composeRule.onNodeWithTag("reader-custom-brightness-switch").performScrollTo().performClick()
            composeRule.onNodeWithText("完成").performScrollTo().performClick()
            assertEquals(io.github.hgwdwi.tsubakireader.next.reader.MangaReaderBackground.WHITE,
                MangaReaderStore(context).readerBackground())
            assertTrue(MangaReaderStore(context).customBrightnessEnabled())
            composeRule.onNodeWithText("3 / 3").assertIsDisplayed()
            composeRule.onNodeWithContentDescription("阅读设置").performClick()
            composeRule.onNodeWithTag("reader-background-black").performScrollTo().performClick()
            composeRule.onNodeWithTag("reader-custom-brightness-switch").performScrollTo().performClick()
            composeRule.onNodeWithText("完成").performScrollTo().performClick()

            // All fit options preserve the active page and persist independently of mode.
            composeRule.onNodeWithContentDescription("阅读设置").performClick()
            composeRule.onNodeWithTag("reader-image-fit-width").performScrollTo().performClick()
            composeRule.onNodeWithTag("reader-image-fit-width").assertIsSelected()
            composeRule.waitUntil(10_000) {
                MangaReaderStore(context).readerImageFit() == io.github.hgwdwi.tsubakireader.next.reader.MangaReaderImageFit.WIDTH
            }
            composeRule.onNodeWithText("完成").performScrollTo().performClick()
            assertEquals(io.github.hgwdwi.tsubakireader.next.reader.MangaReaderImageFit.WIDTH,
                MangaReaderStore(context).readerImageFit())
            composeRule.onNodeWithText("3 / 3").assertIsDisplayed()
            composeRule.onNodeWithContentDescription("第 3 页").assertIsDisplayed()
            composeRule.onNodeWithContentDescription("阅读设置").performClick()
            composeRule.onNodeWithTag("reader-image-fit-original").performScrollTo().performClick()
            composeRule.onNodeWithTag("reader-image-fit-original").assertIsSelected()
            composeRule.waitUntil(10_000) {
                MangaReaderStore(context).readerImageFit() == io.github.hgwdwi.tsubakireader.next.reader.MangaReaderImageFit.ORIGINAL
            }
            composeRule.onNodeWithText("完成").performScrollTo().performClick()
            assertEquals(io.github.hgwdwi.tsubakireader.next.reader.MangaReaderImageFit.ORIGINAL,
                MangaReaderStore(context).readerImageFit())
            composeRule.onNodeWithText("3 / 3").assertIsDisplayed()
            composeRule.onNodeWithContentDescription("阅读设置").performClick()
            composeRule.onNodeWithTag("reader-image-fit-screen").performScrollTo().performClick()
            composeRule.onNodeWithTag("reader-image-fit-screen").assertIsSelected()
            composeRule.waitUntil(10_000) {
                MangaReaderStore(context).readerImageFit() == io.github.hgwdwi.tsubakireader.next.reader.MangaReaderImageFit.SCREEN
            }
            composeRule.onNodeWithText("完成").performScrollTo().performClick()

            // Move to the next chapter; the reader must reload its page references and reset to page 1.
            composeRule.onNodeWithText("后一列表章").performClick()
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithText("第二话").fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithContentDescription("第 1 页")
                        .fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue("Next chapter page references were not requested", engine.loadedChapters.contains("第二话"))

            // Search and select another chapter without leaving the reader.
            composeRule.onNodeWithContentDescription("章节目录").performClick()
            composeRule.onNodeWithTag("reader-chapter-query").performTextReplacement("不存在")
            composeRule.onNodeWithText("没有匹配章节").assertIsDisplayed()
            composeRule.onNodeWithTag("reader-chapter-query").performTextReplacement("第一话")
            composeRule.onNodeWithTag("reader-chapter-option-0").performClick()
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithText("第一话").fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithText("3 / 3").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithContentDescription("章节目录").performClick()
            composeRule.onNodeWithText("当前章节", substring = true).assertIsDisplayed()
            composeRule.onNodeWithText("关闭目录").performClick()
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithText("3 / 3").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.waitUntil(5_000) {
                progress.any { (chapter, page) -> chapter == "第一话" && page >= 1 }
            }
        } finally {
            // Let reader effects finish before clearing their shared on-disk cache.
            composeRule.waitForIdle()
            runBlocking {
                store.saveMode(MangaReadingMode.VERTICAL)
                store.saveSideTapEnabled(true)
                store.saveShowQuickModes(true)
                store.saveReaderBackground(io.github.hgwdwi.tsubakireader.next.reader.MangaReaderBackground.BLACK)
                store.saveCustomBrightnessEnabled(false)
                store.saveReaderImageFit(io.github.hgwdwi.tsubakireader.next.reader.MangaReaderImageFit.SCREEN)
                store.clearCache()
            }
        }
    }

    @Test
    fun webtoonModeLoadsNextChapterOnDemandAndStoresProgressPerChapter() {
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
            3 to png(Color.YELLOW),
            4 to png(Color.CYAN),
        )
        val engine = ReaderFixtureEngine(images, pageCount = 5)
        val source = SourceDescriptor(
            id = "webtoon-continuous-fixture",
            name = "Webtoon continuous fixture",
            baseUrl = "https://webtoon-continuous.example/",
            rawConfiguration = "{}",
            enabled = false,
        )
        val chapters = listOf(
            MangaChapter("第一话", "https://webtoon-continuous.example/chapter/1", 0),
            MangaChapter("第二话", "https://webtoon-continuous.example/chapter/2", 1),
            MangaChapter("第三话", "https://webtoon-continuous.example/chapter/3", 2),
        )
        val session = MangaReaderSession(
            source = source,
            revision = "webtoon-continuous-v1",
            engine = engine,
            bookTitle = "条漫连续阅读测试",
            bookKey = "https://webtoon-continuous.example/comic",
            chapters = chapters,
            chapterIndex = 0,
            pages = engine.pagesFor(chapters[0]),
        )
        val progress = CopyOnWriteArrayList<Pair<String, Int>>()
        val secondSession = session.withChapter(1, engine.pagesFor(chapters[1]))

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

            composeRule.onNodeWithText("条漫连续").performScrollTo().performClick()
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithContentDescription("第一话 · 第 1 页")
                    .fetchSemanticsNodes().isNotEmpty()
            }

            val list = composeRule.onNodeWithTag("webtoon-continuous-list")
            list.performScrollToNode(hasContentDescription("第一话 · 第 5 页"))
            composeRule.waitUntil(10_000) {
                engine.loadedChapters.contains("第二话")
            }
            // Scroll far enough that the first visible item belongs to chapter two.
            // The previous chapter's last page may remain partially visible otherwise.
            list.performScrollToNode(hasContentDescription("第二话 · 第 2 页"))
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithText("第二话").fetchSemanticsNodes().isNotEmpty() &&
                    progress.any { (chapter, _) -> chapter == "第二话" }
            }

            assertTrue(
                "The first chapter progress must advance independently before crossing the boundary",
                store.restore(session) >= 1,
            )
            assertTrue(
                "The second chapter must persist its own progress without overwriting chapter one",
                store.restore(secondSession) in 0..1,
            )
            assertTrue("The next chapter should be loaded only when the reader approaches the end",
                engine.loadedChapters.contains("第二话"))
            assertTrue("The third chapter must not load before the reader approaches the end of chapter two",
                !engine.loadedChapters.contains("第三话"))

            // The page counter is relative to the currently active chapter, not the
            // first chapter in the continuous list. Jump in both directions and
            // verify that independently persisted chapter-one progress is untouched.
            val firstChapterProgress = store.restore(session)
            composeRule.onNodeWithTag("manga-reader-page-counter").performClick()
            composeRule.onNode(hasSetTextAction()).performTextReplacement("3")
            composeRule.onNodeWithText("跳转").performClick()
            composeRule.waitUntil(20_000) {
                store.restore(secondSession) == 2 &&
                    composeRule.onAllNodesWithText("3 / 5").fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithContentDescription("第二话 · 第 3 页")
                        .fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("manga-reader-page-counter").performClick()
            composeRule.onNode(hasSetTextAction()).performTextReplacement("1")
            composeRule.onNodeWithText("跳转").performClick()
            composeRule.waitUntil(20_000) {
                store.restore(secondSession) == 0 &&
                    composeRule.onAllNodesWithText("1 / 5").fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithContentDescription("第二话 · 第 1 页")
                        .fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals(firstChapterProgress, store.restore(session))
        } finally {
            composeRule.waitForIdle()
            runBlocking {
                store.saveMode(MangaReadingMode.VERTICAL)
                store.clearCache()
            }
        }
    }

    @Test
    fun doublePageReaderKeepsCoverAloneAndRespectsLtrRtlPagePlacement() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = MangaReaderStore(context)
        runBlocking {
            store.clearCache()
            store.saveMode(MangaReadingMode.VERTICAL)
        }

        val colors = listOf(Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW)
        val images = colors.mapIndexed { index, color -> index to png(color) }.toMap()
        val engine = ReaderFixtureEngine(images, pageCount = 4)
        val source = SourceDescriptor(
            id = "double-page-fixture",
            name = "Double page fixture",
            baseUrl = "https://double-page.example/",
            rawConfiguration = "{}",
            enabled = false,
        )
        val chapter = MangaChapter("第一话", "https://double-page.example/chapter/1", 0)
        val session = MangaReaderSession(
            source = source,
            revision = "double-page-v1",
            engine = engine,
            bookTitle = "双页测试漫画",
            bookKey = "https://double-page.example/comic",
            chapters = listOf(chapter),
            chapterIndex = 0,
            pages = engine.pagesFor(chapter),
        )

        fun centerX(description: String): Float =
            composeRule.onNodeWithContentDescription(description).fetchSemanticsNode().boundsInRoot.center.x

        try {
            composeRule.setContent {
                MaterialTheme {
                    MangaReaderScreen(initialSession = session, onClose = {})
                }
            }
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithContentDescription("第 1 页").fetchSemanticsNodes().isNotEmpty()
            }

            composeRule.onNodeWithText("双页从左到右").performScrollTo().performClick()
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithContentDescription("第 1 页").fetchSemanticsNodes().isNotEmpty()
            }
            val rootCenter = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.center.x
            assertTrue("The cover must occupy the right half of the first spread", centerX("第 1 页") > rootCenter)

            composeRule.onNodeWithText("下一页").performClick()
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithContentDescription("第 2 页").fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithContentDescription("第 3 页").fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithText("2–3 / 4").fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue("LTR page 2 must be on the left of page 3", centerX("第 2 页") < centerX("第 3 页"))
            assertEquals("Progress is stored as the first logical page of a spread", 1, store.restore(session))

            composeRule.onNodeWithText("下一页").performClick()
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithContentDescription("第 4 页").fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithText("4 / 4").fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue("The unmatched final LTR page must occupy the left half", centerX("第 4 页") < rootCenter)
            assertEquals(3, store.restore(session))

            composeRule.onNodeWithText("双页从右到左").performScrollTo().performClick()
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithContentDescription("第 4 页").fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue("The unmatched final RTL page must occupy the right half", centerX("第 4 页") > rootCenter)

            composeRule.onNodeWithText("上一页").performClick()
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithContentDescription("第 2 页").fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithContentDescription("第 3 页").fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue("RTL page 3 must be on the left of page 2", centerX("第 3 页") < centerX("第 2 页"))
            assertEquals(1, store.restore(session))

            composeRule.onNodeWithText("上一页").performClick()
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithContentDescription("第 1 页").fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue("The RTL cover must also occupy the right half", centerX("第 1 页") > rootCenter)
            assertEquals(0, store.restore(session))
        } finally {
            composeRule.waitForIdle()
            runBlocking {
                store.saveMode(MangaReadingMode.VERTICAL)
                store.clearCache()
            }
        }
    }

    @Test
    fun switchingIntoDoublePageKeepsTheCurrentLogicalPageInItsSpread() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = MangaReaderStore(context)
        runBlocking {
            store.clearCache()
            store.saveMode(MangaReadingMode.LTR)
        }

        val colors = listOf(Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW)
        val images = colors.mapIndexed { index, color -> index to png(color) }.toMap()
        val engine = ReaderFixtureEngine(images, pageCount = 4)
        val source = SourceDescriptor(
            id = "double-page-switch-fixture",
            name = "Double page switch fixture",
            baseUrl = "https://double-page-switch.example/",
            rawConfiguration = "{}",
            enabled = false,
        )
        val chapter = MangaChapter("第一话", "https://double-page-switch.example/chapter/1", 0)
        val session = MangaReaderSession(
            source = source,
            revision = "double-page-switch-v1",
            engine = engine,
            bookTitle = "双页切换测试漫画",
            bookKey = "https://double-page-switch.example/comic",
            chapters = listOf(chapter),
            chapterIndex = 0,
            pages = engine.pagesFor(chapter),
        )

        try {
            composeRule.setContent {
                MaterialTheme {
                    MangaReaderScreen(initialSession = session, onClose = {}, initialPage = 2)
                }
            }
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithContentDescription("第 3 页").fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithText("3 / 4").fetchSemanticsNodes().isNotEmpty()
            }

            // Page 3 (zero-based index 2) belongs to the 2–3 spread. Changing pageCount
            // must not leave the pager on spread index 2 and accidentally jump to page 4.
            composeRule.onNodeWithText("双页从左到右").performScrollTo().performClick()
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithContentDescription("第 2 页").fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithContentDescription("第 3 页").fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithText("2–3 / 4").fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals("Progress anchors to the first logical page in the spread", 1, store.restore(session))

            composeRule.onNodeWithText("横向从左到右").performScrollTo().performClick()
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithContentDescription("第 2 页").fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithText("2 / 4").fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals("Returning to single-page mode must preserve the spread anchor", 1, store.restore(session))
        } finally {
            composeRule.waitForIdle()
            runBlocking {
                store.saveMode(MangaReadingMode.VERTICAL)
                store.clearCache()
            }
        }
    }

    @Test
    fun offlineOnlyReaderShowsReDownloadInstructionsWhenSavedPageIsMissing() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = MangaReaderStore(context)
        val offlineStore = MangaOfflineChapterStore(context)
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
            id = "offline-error-ui-fixture",
            name = "Offline error UI fixture",
            baseUrl = "https://offline-error.example/",
            rawConfiguration = "{}",
            enabled = false,
        )
        val chapter = MangaChapter("离线测试章节", "https://offline-error.example/chapter/1", 0)
        val session = MangaReaderSession(
            source = source,
            revision = "offline-error-ui-v1",
            engine = engine,
            bookTitle = "离线错误提示测试",
            bookKey = "https://offline-error.example/comic",
            chapters = listOf(chapter),
            chapterIndex = 0,
            pages = engine.pagesFor(chapter),
        )
        val pageFile = File(context.filesDir, "manga-offline-v1/${session.chapterKey}/0.img")
        runBlocking {
            offlineStore.delete(session.chapterKey)
            offlineStore.download(session)
        }
        assertTrue("The downloaded page must exist before simulating deletion", pageFile.delete())

        try {
            composeRule.setContent {
                MaterialTheme {
                    MangaReaderScreen(
                        initialSession = session.copy(engine = OfflineOnlyMangaSourceEngine),
                        onClose = {},
                    )
                }
            }
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithText(
                    "离线章节图片缺失或损坏，请返回离线管理重新下载该章节"
                ).fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue(
                composeRule.onAllNodesWithText("重试本页").fetchSemanticsNodes().isEmpty()
            )
        } finally {
            composeRule.waitForIdle()
            runBlocking {
                offlineStore.delete(session.chapterKey)
                store.saveMode(MangaReadingMode.VERTICAL)
                store.clearCache()
            }
        }
    }

    private fun png(color: Int): ByteArray = png(240, 320, color)

    private fun png(width: Int, height: Int, color: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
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
        private val pageCount: Int = 3,
    ) : MangaSourceEngine {
        override val engineId: String = "reader-ui-fixture"
        val loadedChapters = CopyOnWriteArrayList<String>()

        fun pagesFor(chapter: MangaChapter) = (0 until pageCount).map { index ->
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
