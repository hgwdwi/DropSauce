package io.github.hgwdwi.tsubakireader.next

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hgwdwi.tsubakireader.next.reader.MangaOfflineChapterStore
import io.github.hgwdwi.tsubakireader.next.reader.ReaderBitmapLease
import io.github.hgwdwi.tsubakireader.next.reader.ReaderBitmapLeaseEffect
import io.github.hgwdwi.tsubakireader.next.reader.ReaderImageDecodeScheduler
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MangaReaderUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun zoomScale(tag: String): Float? = runCatching {
        composeRule.onNodeWithTag(tag)
            .fetchSemanticsNode().config[SemanticsProperties.StateDescription]
    }.getOrNull()
        ?.removePrefix("缩放 ")
        ?.removeSuffix("×")
        ?.toFloatOrNull()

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
        val scheduler = ReaderImageDecodeScheduler.shared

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

            assertTrue(
                "Region-tiled pages must keep their bounded tile surface instead of enabling full-page zoom",
                composeRule.onAllNodesWithTag("manga-reader-vertical-image")
                    .fetchSemanticsNodes().isEmpty(),
            )

            composeRule.onNodeWithTag("webtoon-tile-list")
                .performScrollToNode(hasContentDescription(lastTile))
            composeRule.waitUntil(15_000) {
                composeRule.onAllNodesWithContentDescription(lastTile)
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.waitUntil(5_000) {
                store.restoreTileScrollPosition(session.cacheKey(0), info.geometryKey, info.tileCount).first == info.tileCount - 1
            }

            val tileList = composeRule.onNodeWithTag("webtoon-tile-list")
            repeat(3) {
                tileList.performScrollToNode(hasContentDescription(firstTile))
                composeRule.waitUntil(10_000) {
                    composeRule.onAllNodesWithContentDescription(firstTile)
                        .fetchSemanticsNodes().isNotEmpty()
                }
                assertTrue("Tile scrolling must keep retained bitmap memory bounded", scheduler.reservedPixelUnits <= 8)

                tileList.performScrollToNode(hasContentDescription(lastTile))
                composeRule.waitUntil(10_000) {
                    composeRule.onAllNodesWithContentDescription(lastTile)
                        .fetchSemanticsNodes().isNotEmpty()
                }
                assertTrue("Off-screen tiles must release their bitmap reservations", scheduler.reservedPixelUnits <= 8)
            }

            composeRule.runOnIdle { showReader.value = false }
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag("webtoon-tile-list").fetchSemanticsNodes().isEmpty() &&
                    scheduler.reservedPixelUnits == 0
            }
            composeRule.runOnIdle { showReader.value = true }
            composeRule.waitUntil(15_000) {
                composeRule.onAllNodesWithContentDescription(lastTile)
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.runOnIdle { showReader.value = false }
            composeRule.waitUntil(5_000) { scheduler.reservedPixelUnits == 0 }
        } finally {
            composeRule.waitForIdle()
            runBlocking {
                store.saveMode(MangaReadingMode.VERTICAL)
                store.clearCache()
            }
            store.dispose()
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
            // Position the inner list at the final tile, then wait for its actual bitmap.
            // A fling can otherwise pass the last tile before its asynchronous decode finishes
            // and detach it before the test can sample its content description.
            // The handoff itself below still uses a real touch gesture.
            composeRule.onNodeWithTag("webtoon-tile-list").performScrollToIndex(info.tileCount - 1)
            composeRule.waitUntil(15_000) {
                composeRule.onAllNodesWithContentDescription(lastTile)
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithContentDescription(lastTile).assertIsDisplayed()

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
            var innerValueBeforeHandoff = 0f
            var innerMaxBeforeHandoff = 0f
            var outerHandoffObserved = false

            // A single swipe can finish the inner list and hand its remaining delta
            // to the outer list. That can remove the inner node from composition, so
            // re-read semantics after each gesture and stop as soon as the parent moves.
            for (step in 0 until 12) {
                val innerRange = verticalScrollRange("webtoon-tile-list") ?: break
                innerValueBeforeHandoff = innerRange.first
                innerMaxBeforeHandoff = innerRange.second
                if (innerRange.first >= innerRange.second - 1f) break

                val gesture = runCatching {
                    composeRule.onNodeWithTag("webtoon-tile-list").performTouchInput { swipeUp() }
                }
                composeRule.waitForIdle()

                val innerAfterGesture = verticalScrollRange("webtoon-tile-list")
                if (innerAfterGesture != null) {
                    innerValueBeforeHandoff = innerAfterGesture.first
                    innerMaxBeforeHandoff = innerAfterGesture.second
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
            // The parent may have moved before the next page's asynchronous decode completes.
            composeRule.waitUntil(15_000) {
                composeRule.onAllNodesWithContentDescription(secondPage)
                    .fetchSemanticsNodes().isNotEmpty()
            }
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
            bookKey = "https://reader-ui.example/comic/${System.currentTimeMillis()}",
            chapters = chapters,
            chapterIndex = 0,
            pages = engine.pagesFor(chapters[0]),
        )
        val progress = CopyOnWriteArrayList<Pair<String, Int>>()
        val chapterTransitions = CopyOnWriteArrayList<Triple<String, String, Int>>()

        try {
            composeRule.setContent {
                MaterialTheme {
                    MangaReaderScreen(
                        initialSession = session,
                        onClose = {},
                        onProgress = { current, page -> progress += current.chapter.title to page },
                        onChapterChanged = { previous, current, page ->
                            chapterTransitions += Triple(previous.chapter.title, current.chapter.title, page)
                        },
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
                chapterTransitions.any { (previous, chapter, page) -> previous == "第一话" && chapter == "第二话" && page == 0 } &&
                    progress.any { (chapter, page) -> chapter == "第二话" && page == 0 }
            }
            assertTrue(
                "The chapter transition must be emitted before the user advances its first page",
                chapterTransitions.contains(Triple("第一话", "第二话", 0)),
            )
            assertTrue("The prior chapter's reading progress must remain recorded",
                progress.any { (chapter, page) -> chapter == "第一话" && page >= 1 })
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
    fun chapterSwitchIsSerializedWhileTheRequestedChapterIsLoading() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = MangaReaderStore(context)
        runBlocking {
            store.clearCache()
            store.saveMode(MangaReadingMode.VERTICAL)
        }

        val unique = System.currentTimeMillis()
        val loadStarted = CountDownLatch(1)
        val releaseLoad = CountDownLatch(1)
        val images = mapOf(
            0 to png(Color.RED),
            1 to png(Color.GREEN),
            2 to png(Color.BLUE),
        )
        val engine = ReaderFixtureEngine(
            images = images,
            blockedChapterTitle = "第二话",
            pageLoadStarted = loadStarted,
            releasePageLoad = releaseLoad,
        )
        val source = SourceDescriptor(
            id = "reader-rapid-switch-fixture-$unique",
            name = "Rapid switch fixture",
            baseUrl = "https://reader-rapid-switch.example/",
            rawConfiguration = "{}",
            enabled = false,
        )
        val chapters = listOf(
            MangaChapter("第一话", "https://reader-rapid-switch.example/chapter/1", 0),
            MangaChapter("第二话", "https://reader-rapid-switch.example/chapter/2", 1),
        )
        val session = MangaReaderSession(
            source = source,
            revision = "rapid-switch-v1-$unique",
            engine = engine,
            bookTitle = "快速切章测试",
            bookKey = "https://reader-rapid-switch.example/comic/$unique",
            chapters = chapters,
            chapterIndex = 0,
            pages = engine.pagesFor(chapters[0]),
        )
        val transitions = CopyOnWriteArrayList<String>()

        try {
            composeRule.setContent {
                MaterialTheme {
                    MangaReaderScreen(
                        initialSession = session,
                        onClose = {},
                        onChapterChanged = { _, next, _ -> transitions += next.chapter.title },
                    )
                }
            }
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithContentDescription("第 1 页")
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("横向从左到右").performClick()
            composeRule.onNodeWithText("后一列表章").performClick()

            composeRule.waitUntil(10_000) { loadStarted.count == 0L }
            composeRule.onNodeWithText("后一列表章").assertIsNotEnabled()
            assertEquals(
                "Only the first tap may request the chapter while its load is in flight",
                1,
                engine.loadedChapters.count { it == "第二话" },
            )

            releaseLoad.countDown()
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithText("第二话").fetchSemanticsNodes().isNotEmpty() &&
                    transitions.contains("第二话")
            }
            assertEquals("One serialized chapter transition must be committed", listOf("第二话"), transitions.toList())
            assertEquals(1, engine.loadedChapters.count { it == "第二话" })
        } finally {
            releaseLoad.countDown()
            runCatching { composeRule.waitForIdle() }
            runBlocking {
                store.saveMode(MangaReadingMode.VERTICAL)
                store.clearCache()
            }
        }
    }

    @Test
    fun pagedReaderSupportsPinchZoomAndKeepsPagerLockedWhileZoomed() {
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
            id = "reader-pinch-zoom-fixture",
            name = "Reader pinch zoom fixture",
            baseUrl = "https://reader-pinch-zoom.example/",
            rawConfiguration = "{}",
            enabled = false,
        )
        val chapter = MangaChapter("第一话", "https://reader-pinch-zoom.example/chapter/1", 0)
        val session = MangaReaderSession(
            source = source,
            revision = "pinch-zoom-v1",
            engine = engine,
            bookTitle = "缩放手势测试",
            bookKey = "https://reader-pinch-zoom.example/comic",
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
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithContentDescription("第 1 页")
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("横向从左到右").performScrollTo().performClick()
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithTag("manga-reader-paged-image")
                    .fetchSemanticsNodes().isNotEmpty()
            }

            composeRule.onNodeWithTag("manga-reader-paged-image").performTouchInput {
                val anchor = center
                down(0, anchor + Offset(-40f, 0f))
                down(1, anchor + Offset(40f, 0f))
                moveTo(0, anchor + Offset(-90f, 0f), 100)
                moveTo(1, anchor + Offset(90f, 0f), 100)
                up(0)
                up(1)
            }
            composeRule.waitUntil(10_000) {
                zoomScale("manga-reader-paged-image")?.let { it > 1.5f } == true
            }

            // At >1×, a one-finger drag pans the image instead of advancing the pager.
            composeRule.onNodeWithTag("manga-reader-paged-image").performTouchInput {
                val anchor = center
                down(0, anchor)
                moveTo(0, anchor + Offset(70f, 35f), 100)
                up(0)
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("1 / 3").assertIsDisplayed()
            composeRule.onNodeWithContentDescription("第 1 页").assertIsDisplayed()
        } finally {
            composeRule.waitForIdle()
            runBlocking {
                store.saveMode(MangaReadingMode.VERTICAL)
                store.clearCache()
            }
        }
    }

    @Test
    fun doublePageSpreadSupportsPinchZoomAsOneCanvas() {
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
        )
        val engine = ReaderFixtureEngine(images, pageCount = 4)
        val source = SourceDescriptor(
            id = "reader-spread-zoom-fixture",
            name = "Reader spread zoom fixture",
            baseUrl = "https://reader-spread-zoom.example/",
            rawConfiguration = "{}",
            enabled = false,
        )
        val chapter = MangaChapter("第一话", "https://reader-spread-zoom.example/chapter/1", 0)
        val session = MangaReaderSession(
            source = source,
            revision = "spread-zoom-v1",
            engine = engine,
            bookTitle = "双页缩放测试",
            bookKey = "https://reader-spread-zoom.example/comic",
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
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithContentDescription("第 1 页")
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("双页从左到右").performScrollTo().performClick()
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithTag("manga-reader-spread")
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("下一页").performClick()
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithContentDescription("第 2 页").fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithContentDescription("第 3 页").fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithText("2–3 / 4").fetchSemanticsNodes().isNotEmpty()
            }

            composeRule.onNodeWithTag("manga-reader-spread").performTouchInput {
                val anchor = center
                down(0, anchor + Offset(-60f, 0f))
                down(1, anchor + Offset(60f, 0f))
                moveTo(0, anchor + Offset(-130f, 0f), 100)
                moveTo(1, anchor + Offset(130f, 0f), 100)
                up(0)
                up(1)
            }
            composeRule.waitUntil(10_000) {
                zoomScale("manga-reader-spread")?.let { it > 1.5f } == true
            }

            composeRule.onNodeWithTag("manga-reader-spread").performTouchInput {
                val anchor = center
                down(0, anchor)
                moveTo(0, anchor + Offset(60f, 20f), 100)
                up(0)
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("2–3 / 4").assertIsDisplayed()
            composeRule.onNodeWithContentDescription("第 2 页").assertIsDisplayed()
            composeRule.onNodeWithContentDescription("第 3 页").assertIsDisplayed()
        } finally {
            composeRule.waitForIdle()
            runBlocking {
                store.saveMode(MangaReadingMode.VERTICAL)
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
            bookKey = "https://webtoon-continuous.example/comic/${System.currentTimeMillis()}",
            chapters = chapters,
            chapterIndex = 0,
            pages = engine.pagesFor(chapters[0]),
        )
        val progress = CopyOnWriteArrayList<Pair<String, Int>>()
        val chapterTransitions = CopyOnWriteArrayList<Triple<String, String, Int>>()
        val activeSession = mutableStateOf(session)
        val secondSession = session.withChapter(1, engine.pagesFor(chapters[1]))

        try {
            composeRule.setContent {
                MaterialTheme {
                    MangaReaderScreen(
                        initialSession = activeSession.value,
                        onClose = {},
                        onProgress = { current, page -> progress += current.chapter.title to page },
                        onChapterChanged = { previous, current, page ->
                            chapterTransitions += Triple(previous.chapter.title, current.chapter.title, page)
                            // Mirror MainActivity: the host updates the durable resume target.
                            activeSession.value = current
                        },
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
                    progress.any { (chapter, _) -> chapter == "第二话" } &&
                    chapterTransitions.any { (previous, chapter, _) -> previous == "第一话" && chapter == "第二话" }
            }

            assertTrue(
                "Crossing into the next webtoon chapter must emit a resume-target transition",
                chapterTransitions.any { (previous, chapter, _) -> previous == "第一话" && chapter == "第二话" },
            )
            // The host's resume target changes at the boundary, but continuous scrolling must
            // retain the earlier chapter so readers can scroll back without losing their place.
            list.performScrollToNode(hasContentDescription("第一话 · 第 5 页"))
            composeRule.onNodeWithContentDescription("第一话 · 第 5 页").assertIsDisplayed()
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
        } finally {
            composeRule.waitForIdle()
            runBlocking {
                store.saveMode(MangaReadingMode.VERTICAL)
                store.clearCache()
            }
        }
    }

    @Test
    fun webtoonBoundaryWarmsFirstPageWithoutAdvancingResumeOrLoadingThirdChapter() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = MangaReaderStore(context)
        runBlocking {
            store.clearCache()
            store.saveMode(MangaReadingMode.WEBTOON)
        }

        val pageCount = 12
        val unique = System.currentTimeMillis()
        val images = (0 until pageCount).associateWith { png(Color.CYAN) }
        val engine = ReaderFixtureEngine(images, pageCount = pageCount)
        val source = SourceDescriptor(
            id = "webtoon-boundary-fixture-$unique",
            name = "Webtoon boundary fixture",
            baseUrl = "https://webtoon-boundary.example/",
            rawConfiguration = "{}",
            enabled = false,
        )
        val chapters = (1..3).map { number ->
            MangaChapter("边界第 $number 话", "https://webtoon-boundary.example/chapter/$number", number - 1)
        }
        val session = MangaReaderSession(
            source = source,
            revision = "boundary-v1-$unique",
            engine = engine,
            bookTitle = "章节首图预热测试",
            bookKey = "https://webtoon-boundary.example/comic/$unique",
            chapters = chapters,
            chapterIndex = 0,
            pages = engine.pagesFor(chapters[0]),
        )
        val nextSession = session.withChapter(1, engine.pagesFor(chapters[1]))
        val firstNextUrl = nextSession.pages.first().imageUrl
        val progress = CopyOnWriteArrayList<Pair<Int, Int>>()
        val transitions = CopyOnWriteArrayList<Int>()
        val showReader = mutableStateOf(true)

        try {
            composeRule.setContent {
                if (showReader.value) {
                    MaterialTheme {
                        MangaReaderScreen(
                            initialSession = session,
                            onClose = {},
                            onProgress = { current, page -> progress += current.chapterIndex to page },
                            onChapterChanged = { _, next, _ -> transitions += next.chapterIndex },
                        )
                    }
                }
            }
            composeRule.waitUntil(15_000) {
                composeRule.onAllNodesWithContentDescription("边界第 1 话 · 第 1 页")
                    .fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue("Do not resolve a distant next chapter", engine.loadedChapters.isEmpty())

            val list = composeRule.onNodeWithTag("webtoon-continuous-list")
            // Position the viewport within the three-page look-ahead window while
            // leaving the next chapter outside the visible area.
            val warmStartedAt = SystemClock.elapsedRealtimeNanos()
            list.performScrollToIndex(pageCount - 3)
            composeRule.waitUntil(15_000) {
                engine.requestedImageUrls.contains(firstNextUrl)
            }
            val warmRequestStartedMs = (SystemClock.elapsedRealtimeNanos() - warmStartedAt) / 1_000_000L
            assertEquals(listOf(chapters[1].title), engine.loadedChapters.toList())
            assertTrue("Prewarming must not report a chapter transition", transitions.isEmpty())
            assertTrue("Prewarming must not commit next-chapter progress", progress.none { it.first == 1 })
            assertEquals(0, store.restore(nextSession))
            assertTrue(
                "The warm chapter's first bitmap should not be active yet",
                composeRule.onAllNodesWithContentDescription("边界第 2 话 · 第 1 页")
                    .fetchSemanticsNodes().isEmpty(),
            )

            // The encoded cache must satisfy a later visible read without another source request.
            // This duration includes any remaining in-flight warmup and bitmap decode.
            val targetPageRequestsBefore = engine.requestedImageUrls.count { it == firstNextUrl }
            val readStartedAt = SystemClock.elapsedRealtimeNanos()
            runBlocking { store.image(nextSession, 0).recycle() }
            val cacheReadMs = (SystemClock.elapsedRealtimeNanos() - readStartedAt) / 1_000_000L
            val targetPageRequestsAfter = engine.requestedImageUrls.count { it == firstNextUrl }
            assertEquals(1, targetPageRequestsBefore)
            assertEquals(1, targetPageRequestsAfter)

            list.performScrollToIndex(0)
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithContentDescription("边界第 1 话 · 第 1 页")
                    .fetchSemanticsNodes().isNotEmpty()
            }
            assertFalse("The third chapter must remain unloaded", engine.loadedChapters.contains(chapters[2].title))
            val nextChapterProgressEvents = progress.count { it.first == 1 }
            val nextChapterTransitions = transitions.count { it == 1 }
            assertEquals(0, nextChapterProgressEvents)
            assertEquals(0, nextChapterTransitions)
            val evidence =
                "MANGA_READER_BOUNDARY_PERF device=${Build.MODEL} api=${Build.VERSION.SDK_INT} pages=$pageCount " +
                    "warmRequestStartedMs=$warmRequestStartedMs cacheReadMs=$cacheReadMs " +
                    "targetPageRequestsBefore=$targetPageRequestsBefore targetPageRequestsAfter=$targetPageRequestsAfter " +
                    "nextChapterLoads=${engine.loadedChapters.count { it == chapters[1].title }} " +
                    "thirdChapterLoads=${engine.loadedChapters.count { it == chapters[2].title }} " +
                    "nextChapterProgressEvents=$nextChapterProgressEvents nextChapterTransitions=$nextChapterTransitions"
            Log.i("MangaAcceptance", evidence)
            InstrumentationRegistry.getInstrumentation().sendStatus(
                0, Bundle().apply { putString("stream", evidence) },
            )
            println(evidence)
        } finally {
            runCatching { composeRule.runOnIdle { showReader.value = false } }
            runBlocking {
                store.saveMode(MangaReadingMode.VERTICAL)
                store.clearCache()
            }
            store.dispose()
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
    fun verticalReaderSupportsPinchZoomAndLocksParentScrollUntilReset() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = MangaReaderStore(context)
        runBlocking {
            store.clearCache()
            store.saveMode(MangaReadingMode.VERTICAL)
        }

        val images = mapOf(
            0 to png(240, 800, Color.RED),
            1 to png(240, 800, Color.GREEN),
            2 to png(240, 800, Color.BLUE),
        )
        val engine = ReaderFixtureEngine(images)
        val source = SourceDescriptor(
            id = "reader-vertical-zoom-fixture",
            name = "Reader vertical zoom fixture",
            baseUrl = "https://reader-vertical-zoom.example/",
            rawConfiguration = "{}",
            enabled = false,
        )
        val chapter = MangaChapter("第一话", "https://reader-vertical-zoom.example/chapter/1", 0)
        val session = MangaReaderSession(
            source = source,
            revision = "vertical-zoom-v1",
            engine = engine,
            bookTitle = "纵向缩放测试",
            bookKey = "https://reader-vertical-zoom.example/comic",
            chapters = listOf(chapter),
            chapterIndex = 0,
            pages = engine.pagesFor(chapter),
        )

        fun verticalRange(): Pair<Float, Float>? = runCatching {
            val node = composeRule.onNodeWithTag("manga-reader-vertical-list").fetchSemanticsNode()
            node.config[SemanticsProperties.VerticalScrollAxisRange].let { range ->
                range.value() to range.maxValue()
            }
        }.getOrNull()

        try {
            composeRule.setContent {
                MaterialTheme {
                    MangaReaderScreen(initialSession = session, onClose = {})
                }
            }
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithTag("manga-reader-vertical-image")
                    .fetchSemanticsNodes().isNotEmpty() &&
                    (verticalRange()?.second ?: 0f) > 0f
            }

            val outerOffsetBeforeZoom = verticalRange()!!.first
            composeRule.onNodeWithTag("manga-reader-vertical-image").performTouchInput {
                val anchor = Offset(center.x, 180f)
                down(0, anchor + Offset(-40f, 0f))
                down(1, anchor + Offset(40f, 0f))
                moveTo(0, anchor + Offset(-90f, 0f), 100)
                moveTo(1, anchor + Offset(90f, 0f), 100)
                up(0)
                up(1)
            }
            composeRule.waitUntil(10_000) {
                zoomScale("manga-reader-vertical-image")?.let { it > 1.5f } == true
            }

            composeRule.onNodeWithTag("manga-reader-vertical-image").performTouchInput {
                val anchor = Offset(center.x, 180f)
                down(0, anchor)
                moveTo(0, anchor + Offset(0f, 70f), 100)
                up(0)
            }
            composeRule.waitForIdle()
            assertEquals(
                "Panning a zoomed page must not move the parent vertical list",
                outerOffsetBeforeZoom,
                verticalRange()!!.first,
                1f,
            )

            composeRule.onNodeWithTag("manga-reader-vertical-image").performTouchInput {
                val anchor = Offset(center.x, 180f)
                down(0, anchor + Offset(-90f, 0f))
                down(1, anchor + Offset(90f, 0f))
                moveTo(0, anchor + Offset(-40f, 0f), 100)
                moveTo(1, anchor + Offset(40f, 0f), 100)
                up(0)
                up(1)
            }
            composeRule.waitUntil(10_000) {
                zoomScale("manga-reader-vertical-image")?.let { it <= 1.01f } == true
            }

            composeRule.onNodeWithTag("manga-reader-vertical-list").performTouchInput { swipeUp() }
            composeRule.waitUntil(10_000) {
                (verticalRange()?.first ?: 0f) > outerOffsetBeforeZoom + 1f
            }
        } finally {
            composeRule.waitForIdle()
            runBlocking {
                store.saveMode(MangaReadingMode.VERTICAL)
                store.clearCache()
            }
            store.dispose()
        }
    }

    @Test
    fun webtoonReaderSupportsPinchZoomAndLocksContinuousScrollUntilReset() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = MangaReaderStore(context)
        runBlocking {
            store.clearCache()
            store.saveMode(MangaReadingMode.VERTICAL)
        }

        val images = mapOf(
            0 to png(240, 800, Color.RED),
            1 to png(240, 800, Color.GREEN),
            2 to png(240, 800, Color.BLUE),
        )
        val engine = ReaderFixtureEngine(images)
        val source = SourceDescriptor(
            id = "reader-webtoon-zoom-fixture",
            name = "Reader webtoon zoom fixture",
            baseUrl = "https://reader-webtoon-zoom.example/",
            rawConfiguration = "{}",
            enabled = false,
        )
        val chapter = MangaChapter("第一话", "https://reader-webtoon-zoom.example/chapter/1", 0)
        val session = MangaReaderSession(
            source = source,
            revision = "webtoon-zoom-v1",
            engine = engine,
            bookTitle = "条漫缩放测试",
            bookKey = "https://reader-webtoon-zoom.example/comic",
            chapters = listOf(chapter),
            chapterIndex = 0,
            pages = engine.pagesFor(chapter),
        )

        fun outerRange(): Pair<Float, Float>? = runCatching {
            val node = composeRule.onNodeWithTag("webtoon-continuous-list").fetchSemanticsNode()
            node.config[SemanticsProperties.VerticalScrollAxisRange].let { range ->
                range.value() to range.maxValue()
            }
        }.getOrNull()

        try {
            composeRule.setContent {
                MaterialTheme {
                    MangaReaderScreen(initialSession = session, onClose = {})
                }
            }
            composeRule.onNodeWithText("条漫连续").performScrollTo().performClick()
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithTag("manga-reader-vertical-image")
                    .fetchSemanticsNodes().isNotEmpty() &&
                    (outerRange()?.second ?: 0f) > 0f
            }

            val outerOffsetBeforeZoom = outerRange()!!.first
            composeRule.onNodeWithTag("manga-reader-vertical-image").performTouchInput {
                val anchor = Offset(center.x, 180f)
                down(0, anchor + Offset(-40f, 0f))
                down(1, anchor + Offset(40f, 0f))
                moveTo(0, anchor + Offset(-90f, 0f), 100)
                moveTo(1, anchor + Offset(90f, 0f), 100)
                up(0)
                up(1)
            }
            composeRule.waitUntil(10_000) {
                zoomScale("manga-reader-vertical-image")?.let { it > 1.5f } == true
            }

            composeRule.onNodeWithTag("manga-reader-vertical-image").performTouchInput {
                val anchor = Offset(center.x, 180f)
                down(0, anchor)
                moveTo(0, anchor + Offset(0f, 70f), 100)
                up(0)
            }
            composeRule.waitForIdle()
            assertEquals(
                "Panning a zoomed Webtoon page must not move the continuous list",
                outerOffsetBeforeZoom,
                outerRange()!!.first,
                1f,
            )

            composeRule.onNodeWithTag("manga-reader-vertical-image").performTouchInput {
                val anchor = Offset(center.x, 180f)
                down(0, anchor + Offset(-90f, 0f))
                down(1, anchor + Offset(90f, 0f))
                moveTo(0, anchor + Offset(-40f, 0f), 100)
                moveTo(1, anchor + Offset(40f, 0f), 100)
                up(0)
                up(1)
            }
            composeRule.waitUntil(10_000) {
                zoomScale("manga-reader-vertical-image")?.let { it <= 1.01f } == true
            }

            composeRule.onNodeWithTag("webtoon-continuous-list").performTouchInput { swipeUp() }
            composeRule.waitUntil(10_000) {
                (outerRange()?.first ?: 0f) > outerOffsetBeforeZoom + 1f
            }
        } finally {
            composeRule.waitForIdle()
            runBlocking {
                store.saveMode(MangaReadingMode.VERTICAL)
                store.clearCache()
            }
            store.dispose()
        }
    }

    @Test
    fun doubleTapZoomsAndResetsInVerticalAndPagedModes() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = MangaReaderStore(context)
        runBlocking {
            store.clearCache()
            store.saveMode(MangaReadingMode.VERTICAL)
        }

        val images = mapOf(
            0 to png(240, 800, Color.RED),
            1 to png(240, 800, Color.GREEN),
            2 to png(240, 800, Color.BLUE),
        )
        val engine = ReaderFixtureEngine(images)
        val source = SourceDescriptor(
            id = "reader-double-tap-fixture",
            name = "Reader double tap fixture",
            baseUrl = "https://reader-double-tap.example/",
            rawConfiguration = "{}",
            enabled = false,
        )
        val chapter = MangaChapter("第一话", "https://reader-double-tap.example/chapter/1", 0)
        val session = MangaReaderSession(
            source = source,
            revision = "double-tap-v1",
            engine = engine,
            bookTitle = "双击缩放测试",
            bookKey = "https://reader-double-tap.example/comic",
            chapters = listOf(chapter),
            chapterIndex = 0,
            pages = engine.pagesFor(chapter),
        )

        fun stateDescription(tag: String): String? = runCatching {
            composeRule.onNodeWithTag(tag).fetchSemanticsNode()
                .config[SemanticsProperties.StateDescription]
        }.getOrNull()

        try {
            composeRule.setContent {
                MaterialTheme {
                    MangaReaderScreen(initialSession = session, onClose = {})
                }
            }
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithTag("manga-reader-vertical-image")
                    .fetchSemanticsNodes().isNotEmpty()
            }

            composeRule.onNodeWithTag("manga-reader-vertical-image").performTouchInput {
                doubleClick(Offset(center.x, 180f))
            }
            composeRule.waitUntil(10_000) {
                stateDescription("manga-reader-vertical-image") == "缩放 2.5×"
            }

            composeRule.onNodeWithTag("manga-reader-vertical-image").performTouchInput {
                doubleClick(Offset(center.x, 180f))
            }
            composeRule.waitUntil(10_000) {
                stateDescription("manga-reader-vertical-image") == "缩放 1×"
            }

            composeRule.onNodeWithText("横向从左到右").performScrollTo().performClick()
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithTag("manga-reader-paged-image")
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("manga-reader-paged-image").performTouchInput {
                doubleClick()
            }
            composeRule.waitUntil(10_000) {
                stateDescription("manga-reader-paged-image") == "缩放 2.5×"
            }

            composeRule.onNodeWithTag("manga-reader-paged-image").performTouchInput {
                doubleClick()
            }
            composeRule.waitUntil(10_000) {
                stateDescription("manga-reader-paged-image") == "缩放 1×"
            }

            composeRule.onNodeWithText("双页从左到右").performScrollTo().performClick()
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithTag("manga-reader-spread")
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("manga-reader-spread").performTouchInput {
                doubleClick()
            }
            composeRule.waitUntil(10_000) {
                stateDescription("manga-reader-spread") == "缩放 2.5×"
            }

            composeRule.onNodeWithTag("manga-reader-spread").performTouchInput {
                doubleClick()
            }
            composeRule.waitUntil(10_000) {
                stateDescription("manga-reader-spread") == "缩放 1×"
            }
        } finally {
            composeRule.waitForIdle()
            runBlocking {
                store.saveMode(MangaReadingMode.VERTICAL)
                store.clearCache()
            }
            store.dispose()
        }
    }

    @Test
    fun webtoonDoubleTapZoomLocksContinuousScrollUntilReset() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = MangaReaderStore(context)
        runBlocking {
            store.clearCache()
            store.saveMode(MangaReadingMode.WEBTOON)
        }

        val images = mapOf(
            0 to png(240, 800, Color.RED),
            1 to png(240, 800, Color.GREEN),
            2 to png(240, 800, Color.BLUE),
        )
        val engine = ReaderFixtureEngine(images)
        val source = SourceDescriptor(
            id = "reader-webtoon-double-tap-fixture",
            name = "Reader Webtoon double tap fixture",
            baseUrl = "https://reader-webtoon-double-tap.example/",
            rawConfiguration = "{}",
            enabled = false,
        )
        val chapter = MangaChapter(
            "第一话",
            "https://reader-webtoon-double-tap.example/chapter/1",
            0,
        )
        val session = MangaReaderSession(
            source = source,
            revision = "webtoon-double-tap-v1",
            engine = engine,
            bookTitle = "条漫双击缩放测试",
            bookKey = "https://reader-webtoon-double-tap.example/comic",
            chapters = listOf(chapter),
            chapterIndex = 0,
            pages = engine.pagesFor(chapter),
        )

        fun outerOffset(): Float? = runCatching {
            val node = composeRule.onNodeWithTag("webtoon-continuous-list").fetchSemanticsNode()
            node.config[SemanticsProperties.VerticalScrollAxisRange].value()
        }.getOrNull()

        fun zoomLabel(): String? = runCatching {
            composeRule.onNodeWithTag("manga-reader-vertical-image").fetchSemanticsNode()
                .config[SemanticsProperties.StateDescription]
        }.getOrNull()

        try {
            composeRule.setContent {
                MaterialTheme {
                    MangaReaderScreen(initialSession = session, onClose = {})
                }
            }
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithTag("manga-reader-vertical-image")
                    .fetchSemanticsNodes().isNotEmpty() &&
                    (outerOffset() ?: -1f) >= 0f
            }

            val beforeZoom = outerOffset()!!
            composeRule.onNodeWithTag("manga-reader-vertical-image").performTouchInput {
                doubleClick(Offset(center.x, 180f))
            }
            composeRule.waitUntil(10_000) { zoomLabel() == "缩放 2.5×" }

            composeRule.onNodeWithTag("webtoon-continuous-list").performTouchInput { swipeUp() }
            composeRule.waitForIdle()
            assertEquals(
                "A zoomed Webtoon page must hold the continuous list in place",
                beforeZoom,
                outerOffset()!!,
                1f,
            )

            composeRule.onNodeWithTag("manga-reader-vertical-image").performTouchInput {
                doubleClick(Offset(center.x, 180f))
            }
            composeRule.waitUntil(10_000) { zoomLabel() == "缩放 1×" }

            composeRule.onNodeWithTag("webtoon-continuous-list").performTouchInput { swipeUp() }
            composeRule.waitUntil(10_000) { (outerOffset() ?: 0f) > beforeZoom + 1f }
        } finally {
            composeRule.waitForIdle()
            runBlocking {
                store.saveMode(MangaReadingMode.VERTICAL)
                store.clearCache()
            }
            store.dispose()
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

    @Test
    fun transientImageFetchFailureCanRecoverByRetryingTheCurrentPage() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = MangaReaderStore(context)
        runBlocking {
            store.clearCache()
            store.saveMode(MangaReadingMode.VERTICAL)
        }

        val image = png(Color.MAGENTA)
        val engine = ReaderFixtureEngine(
            images = mapOf(0 to image),
            pageCount = 1,
            failuresBeforeSuccess = 1,
        )
        val source = SourceDescriptor(
            id = "reader-network-retry-fixture",
            name = "Reader network retry fixture",
            baseUrl = "https://reader-network-retry.example/",
            rawConfiguration = "{}",
            enabled = false,
        )
        val chapter = MangaChapter(
            "重试章节",
            "https://reader-network-retry.example/chapter/1",
            0,
        )
        val session = MangaReaderSession(
            source = source,
            revision = "network-retry-v1",
            engine = engine,
            bookTitle = "网络恢复测试",
            bookKey = "https://reader-network-retry.example/comic",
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
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithText("临时网络中断")
                    .fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals("The first request must fail before retry", 1, engine.imageRequests.get())

            composeRule.onNodeWithText("重试本页").performClick()
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithContentDescription("第 1 页")
                    .fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals("Retry must issue one fresh image request", 2, engine.imageRequests.get())
        } finally {
            composeRule.waitForIdle()
            runBlocking { store.clearCache() }
            store.dispose()
        }
    }

    @Test
    fun continuousReaderReleasesOffscreenBitmapsDuringRepeatedLongChapterScrolls() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = MangaReaderStore(context)
        runBlocking {
            store.clearCache()
            store.saveMode(MangaReadingMode.VERTICAL)
        }

        val pageCount = 72
        val imageBytes = png(240, 320, Color.DKGRAY)
        val engine = ReaderFixtureEngine(
            images = (0 until pageCount).associateWith { imageBytes },
            pageCount = pageCount,
        )
        val source = SourceDescriptor(
            id = "reader-scroll-stress-fixture",
            name = "Reader scroll stress fixture",
            baseUrl = "https://reader-scroll-stress.example/",
            rawConfiguration = "{}",
            enabled = false,
        )
        val chapter = MangaChapter(
            "第一话",
            "https://reader-scroll-stress.example/chapter/1",
            0,
        )
        val session = MangaReaderSession(
            source = source,
            revision = "scroll-stress-v1",
            engine = engine,
            bookTitle = "连续阅读内存压力测试",
            bookKey = "https://reader-scroll-stress.example/comic",
            chapters = listOf(chapter),
            chapterIndex = 0,
            pages = engine.pagesFor(chapter),
        )
        val showReader = mutableStateOf(true)
        val scheduler = ReaderImageDecodeScheduler.shared

        try {
            composeRule.setContent {
                if (showReader.value) {
                    MaterialTheme {
                        MangaReaderScreen(initialSession = session, onClose = {})
                    }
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
            val checkpoints = listOf(12, 24, 36, 48, 60, 72, 1, 36, 72)
            repeat(2) {
                checkpoints.forEach { page ->
                    val description = "第一话 · 第 $page 页"
                    list.performScrollToNode(hasContentDescription(description))
                    composeRule.waitUntil(10_000) {
                        composeRule.onAllNodesWithContentDescription(description)
                            .fetchSemanticsNodes().isNotEmpty() &&
                            scheduler.reservedPixelUnits <= 12
                    }
                    assertTrue(
                        "Off-screen page bitmaps must be evicted during long continuous reading",
                        scheduler.reservedPixelUnits <= 12,
                    )
                }
            }

            val composedImages = composeRule.onAllNodesWithContentDescription(
                "第一话 · 第",
                substring = true,
            ).fetchSemanticsNodes().size
            assertTrue(
                "A 72-page chapter must not keep all page bitmaps composed ($composedImages live nodes)",
                composedImages < 12,
            )
            assertTrue(
                "Retained bitmap reservations must stay below the global memory budget",
                scheduler.reservedPixelUnits in 1..scheduler.maxPixelUnits,
            )

            composeRule.runOnIdle { showReader.value = false }
            composeRule.waitUntil(5_000) { scheduler.reservedPixelUnits == 0 }
        } finally {
            composeRule.runOnIdle { showReader.value = false }
            runCatching { composeRule.waitUntil(5_000) { scheduler.reservedPixelUnits == 0 } }
            runBlocking {
                store.saveMode(MangaReadingMode.VERTICAL)
                store.clearCache()
            }
            store.dispose()
        }
    }

    @Test
    fun continuousReaderEmitsColdAndWarmHundredPagePerformanceEvidence() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = MangaReaderStore(context)
        runBlocking {
            store.clearCache()
            store.saveMode(MangaReadingMode.WEBTOON)
        }

        val unique = System.currentTimeMillis()
        val pageCount = 100
        val imageBytes = png(240, 320, Color.DKGRAY)
        val engine = ReaderFixtureEngine(
            images = (0 until pageCount).associateWith { imageBytes },
            pageCount = pageCount,
        )
        val source = SourceDescriptor(
            id = "reader-performance-fixture-$unique",
            name = "Reader performance fixture",
            baseUrl = "https://reader-performance.example/",
            rawConfiguration = "{}",
            enabled = false,
        )
        val chapter = MangaChapter(
            "性能基准",
            "https://reader-performance.example/chapter/1",
            0,
        )
        val session = MangaReaderSession(
            source = source,
            revision = "performance-v1-$unique",
            engine = engine,
            bookTitle = "百页性能基准",
            bookKey = "https://reader-performance.example/comic/$unique",
            chapters = listOf(chapter),
            chapterIndex = 0,
            pages = engine.pagesFor(chapter),
        )
        val showReader = mutableStateOf(true)
        val scheduler = ReaderImageDecodeScheduler.shared
        val sampling = AtomicBoolean(true)
        val peakReservedUnits = AtomicInteger()
        val peakNativePssKb = AtomicInteger()
        val peakTotalPssKb = AtomicInteger()
        val memoryMonitor = Thread({
            while (sampling.get()) {
                peakReservedUnits.updateAndGet { maxOf(it, scheduler.reservedPixelUnits) }
                runCatching {
                    val memory = Debug.MemoryInfo()
                    Debug.getMemoryInfo(memory)
                    peakNativePssKb.updateAndGet { maxOf(it, memory.nativePss) }
                    peakTotalPssKb.updateAndGet { maxOf(it, memory.totalPss) }
                }
                SystemClock.sleep(20)
            }
        }, "manga-reader-perf-memory-monitor").apply { isDaemon = true }

        val coldLatenciesMs = mutableListOf<Long>()
        val warmLatenciesMs = mutableListOf<Long>()
        var firstPaintMs = -1L
        var requestsAfterColdPass = 0
        var requestsAfterWarmPass = 0

        try {
            check(scheduler.reservedPixelUnits == 0) {
                "The performance run must start with no retained reader bitmap reservations"
            }
            memoryMonitor.start()
            val firstPaintStartedAt = SystemClock.elapsedRealtimeNanos()
            composeRule.setContent {
                if (showReader.value) {
                    MaterialTheme {
                        MangaReaderScreen(initialSession = session, onClose = {})
                    }
                }
            }
            val firstPage = "性能基准 · 第 1 页"
            composeRule.waitUntil(15_000) {
                composeRule.onAllNodesWithContentDescription(firstPage)
                    .fetchSemanticsNodes().isNotEmpty()
            }
            firstPaintMs = (SystemClock.elapsedRealtimeNanos() - firstPaintStartedAt) / 1_000_000L

            val list = composeRule.onNodeWithTag("webtoon-continuous-list")
            val checkpoints = listOf(10, 20, 30, 40, 50, 60, 70, 80, 90, 100)
            fun measurePass(targets: List<Int>, output: MutableList<Long>) {
                targets.forEach { page ->
                    val description = "性能基准 · 第 $page 页"
                    val startedAt = SystemClock.elapsedRealtimeNanos()
                    list.performScrollToNode(hasContentDescription(description))
                    composeRule.waitUntil(15_000) {
                        composeRule.onAllNodesWithContentDescription(description)
                            .fetchSemanticsNodes().isNotEmpty() &&
                            scheduler.reservedPixelUnits <= scheduler.maxPixelUnits
                    }
                    output += (SystemClock.elapsedRealtimeNanos() - startedAt) / 1_000_000L
                    assertTrue(
                        "The reader must stay inside its weighted native bitmap budget",
                        scheduler.reservedPixelUnits <= scheduler.maxPixelUnits,
                    )
                }
            }

            // First visit measures encoded-cache misses and native decode on demand.
            measurePass(checkpoints, coldLatenciesMs)
            requestsAfterColdPass = engine.imageRequests.get()

            // Repeat the same checkpoints to measure the warm encoded-cache path.
            measurePass(checkpoints, warmLatenciesMs)
            requestsAfterWarmPass = engine.imageRequests.get()

            val composedImages = composeRule.onAllNodesWithContentDescription(
                "性能基准 · 第",
                substring = true,
            ).fetchSemanticsNodes().size
            assertTrue(
                "A 100-page chapter must not retain every page in the composition window ($composedImages nodes)",
                composedImages < 12,
            )
            assertTrue("The cold pass must include all ten checkpoints", coldLatenciesMs.size == 10)
            assertTrue("The warm pass must include all ten checkpoints", warmLatenciesMs.size == 10)
            assertTrue("First paint latency must be measured", firstPaintMs >= 0L)
            assertTrue("The run must observe native bitmap reservations", peakReservedUnits.get() > 0)
            assertTrue(
                "Observed native bitmap reservations must not exceed the configured budget",
                peakReservedUnits.get() <= scheduler.maxPixelUnits,
            )

            sampling.set(false)
            memoryMonitor.join(2_000)
            val coldP50 = percentileMs(coldLatenciesMs, 0.50)
            val coldP95 = percentileMs(coldLatenciesMs, 0.95)
            val warmP50 = percentileMs(warmLatenciesMs, 0.50)
            val warmP95 = percentileMs(warmLatenciesMs, 0.95)
            val performanceEvidence =
                "MANGA_READER_PERF device=${Build.MODEL} api=${Build.VERSION.SDK_INT} pages=100 firstPaintMs=$firstPaintMs " +
                    "coldP50Ms=$coldP50 coldP95Ms=$coldP95 " +
                    "warmP50Ms=$warmP50 warmP95Ms=$warmP95 " +
                    "peakReservedUnits=${peakReservedUnits.get()} maxReservedUnits=${scheduler.maxPixelUnits} " +
                    "peakNativePssKb=${peakNativePssKb.get()} peakTotalPssKb=${peakTotalPssKb.get()} " +
                    "requestsAfterCold=$requestsAfterColdPass requestsAfterWarm=$requestsAfterWarmPass " +
                    "composedImages=$composedImages"
            Log.i("MangaAcceptance", performanceEvidence)
            // Also publish through the instrumentation stream: adb logcat filtering can
            // drop test-process entries on some emulator images even when the test passes.
            InstrumentationRegistry.getInstrumentation().sendStatus(
                0,
                Bundle().apply { putString("stream", performanceEvidence) },
            )
            println(performanceEvidence)

            composeRule.runOnIdle { showReader.value = false }
            composeRule.waitUntil(5_000) { scheduler.reservedPixelUnits == 0 }
        } finally {
            sampling.set(false)
            runCatching { memoryMonitor.join(2_000) }
            runCatching { composeRule.runOnIdle { showReader.value = false } }
            runCatching { composeRule.waitUntil(5_000) { scheduler.reservedPixelUnits == 0 } }
            runBlocking {
                store.saveMode(MangaReadingMode.VERTICAL)
                store.clearCache()
            }
            store.dispose()
        }
    }

    private fun percentileMs(samples: List<Long>, percentile: Double): Long {
        require(samples.isNotEmpty())
        require(percentile in 0.0..1.0)
        val sorted = samples.sorted()
        val rank = kotlin.math.ceil(sorted.size * percentile).toInt().coerceAtLeast(1)
        return sorted[(rank - 1).coerceAtMost(sorted.lastIndex)]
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


    @Test
    fun continuousReaderRemainsResponsiveDuringRapidFlickBursts() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = MangaReaderStore(context)
        runBlocking {
            store.clearCache()
            store.saveMode(MangaReadingMode.WEBTOON)
        }

        val pageCount = 120
        val unique = System.currentTimeMillis()
        val imageBytes = png(240, 320, Color.DKGRAY)
        val engine = ReaderFixtureEngine(
            images = (0 until pageCount).associateWith { imageBytes },
            pageCount = pageCount,
        )
        val source = SourceDescriptor(
            id = "reader-rapid-flick-fixture-$unique",
            name = "Reader rapid flick fixture",
            baseUrl = "https://reader-rapid-flick.example/",
            rawConfiguration = "{}",
            enabled = false,
        )
        val chapter = MangaChapter(
            "快速滑动",
            "https://reader-rapid-flick.example/chapter/1",
            0,
        )
        val session = MangaReaderSession(
            source = source,
            revision = "rapid-flick-v1-$unique",
            engine = engine,
            bookTitle = "快速滑动稳定性测试",
            bookKey = "https://reader-rapid-flick.example/comic/$unique",
            chapters = listOf(chapter),
            chapterIndex = 0,
            pages = engine.pagesFor(chapter),
        )
        val showReader = mutableStateOf(true)
        val scheduler = ReaderImageDecodeScheduler.shared
        val sampling = AtomicBoolean(true)
        val peakReservedUnits = AtomicInteger()
        val peakNativePssKb = AtomicInteger()
        val peakTotalPssKb = AtomicInteger()
        val memoryMonitor = Thread({
            while (sampling.get()) {
                peakReservedUnits.updateAndGet { maxOf(it, scheduler.reservedPixelUnits) }
                runCatching {
                    val memory = Debug.MemoryInfo()
                    Debug.getMemoryInfo(memory)
                    peakNativePssKb.updateAndGet { maxOf(it, memory.nativePss) }
                    peakTotalPssKb.updateAndGet { maxOf(it, memory.totalPss) }
                }
                SystemClock.sleep(20)
            }
        }, "manga-reader-flick-memory-monitor").apply { isDaemon = true }

        fun decodedPages(): List<Int> =
            composeRule.onAllNodesWithContentDescription("快速滑动 · 第", substring = true)
                .fetchSemanticsNodes()
                .flatMap { node ->
                    node.config[SemanticsProperties.ContentDescription]
                }
                .mapNotNull { description ->
                    Regex("第 (\\d+) 页").find(description)?.groupValues?.getOrNull(1)?.toIntOrNull()
                }

        try {
            check(scheduler.reservedPixelUnits == 0) {
                "The rapid-flick run must start without retained reader bitmap reservations"
            }
            memoryMonitor.start()
            composeRule.setContent {
                if (showReader.value) {
                    MaterialTheme {
                        MangaReaderScreen(initialSession = session, onClose = {})
                    }
                }
            }
            composeRule.waitUntil(15_000) {
                composeRule.onAllNodesWithContentDescription("快速滑动 · 第 1 页")
                    .fetchSemanticsNodes().isNotEmpty()
            }

            val list = composeRule.onNodeWithTag("webtoon-continuous-list")
            val gestureStartedAt = SystemClock.elapsedRealtimeNanos()
            list.performTouchInput {
                repeat(10) { swipeUp(durationMillis = 100) }
            }
            val gestureDispatchMs =
                (SystemClock.elapsedRealtimeNanos() - gestureStartedAt) / 1_000_000L

            val settleStartedAt = SystemClock.elapsedRealtimeNanos()
            composeRule.waitUntil(20_000) {
                decodedPages().maxOrNull()?.let { it >= 6 } == true
            }
            val settleMs = (SystemClock.elapsedRealtimeNanos() - settleStartedAt) / 1_000_000L
            val reachedPage = decodedPages().maxOrNull() ?: 0
            val requestsAfterFlicks = engine.imageRequests.get()
            val composedImages = decodedPages().size

            assertTrue(
                "Ten rapid flicks must advance beyond the initial viewport (reached page $reachedPage)",
                reachedPage >= 6,
            )
            assertTrue(
                "Rapid scrolling must keep the native bitmap budget bounded",
                scheduler.reservedPixelUnits <= scheduler.maxPixelUnits,
            )
            assertTrue(
                "The lazy reader must not retain the entire 120-page chapter ($composedImages decoded images)",
                composedImages < 20,
            )
            assertTrue(
                "Only pages in this chapter may be fetched",
                requestsAfterFlicks in 1..pageCount,
            )
            assertTrue("The memory monitor must observe bitmap reservations", peakReservedUnits.get() > 0)
            assertTrue(
                "Observed bitmap reservations must remain within the configured budget",
                peakReservedUnits.get() <= scheduler.maxPixelUnits,
            )

            // Revisit a page that was already displayed. Count requests for that exact URL,
            // not unrelated speculative downloads that can finish during the cache read.
            val revisitUrl = session.pages[reachedPage - 1].imageUrl
            val warmRevisitPageRequestsBefore = engine.requestedImageUrls.count { it == revisitUrl }
            runBlocking { store.image(session, reachedPage - 1).recycle() }
            val warmRevisitPageRequestsAfter = engine.requestedImageUrls.count { it == revisitUrl }
            assertTrue("The revisited page must have been fetched before", warmRevisitPageRequestsBefore > 0)
            assertEquals(
                "Revisiting a decoded page must not issue another request for that page",
                warmRevisitPageRequestsBefore,
                warmRevisitPageRequestsAfter,
            )

            sampling.set(false)
            memoryMonitor.join(2_000)
            val flickEvidence =
                "MANGA_READER_FLICK_PERF device=${Build.MODEL} api=${Build.VERSION.SDK_INT} pages=$pageCount flicks=10 " +
                    "reachedPage=$reachedPage gestureDispatchMs=$gestureDispatchMs settleMs=$settleMs " +
                    "requests=$requestsAfterFlicks warmRevisitRequests=${engine.imageRequests.get()} " +
                    "warmRevisitPageRequestsBefore=$warmRevisitPageRequestsBefore warmRevisitPageRequestsAfter=$warmRevisitPageRequestsAfter " +
                    "peakReservedUnits=${peakReservedUnits.get()} maxReservedUnits=${scheduler.maxPixelUnits} " +
                    "peakNativePssKb=${peakNativePssKb.get()} peakTotalPssKb=${peakTotalPssKb.get()} " +
                    "composedImages=$composedImages"
            Log.i("MangaAcceptance", flickEvidence)
            InstrumentationRegistry.getInstrumentation().sendStatus(
                0,
                Bundle().apply { putString("stream", flickEvidence) },
            )
            println(flickEvidence)

            composeRule.runOnIdle { showReader.value = false }
            composeRule.waitUntil(5_000) { scheduler.reservedPixelUnits == 0 }
        } finally {
            sampling.set(false)
            runCatching { memoryMonitor.join(2_000) }
            runCatching { composeRule.runOnIdle { showReader.value = false } }
            runCatching { composeRule.waitUntil(5_000) { scheduler.reservedPixelUnits == 0 } }
            runBlocking {
                store.saveMode(MangaReadingMode.VERTICAL)
                store.clearCache()
            }
            store.dispose()
        }
    }

    private class ReaderFixtureEngine(
        private val images: Map<Int, ByteArray>,
        private val pageCount: Int = 3,
        private val failuresBeforeSuccess: Int = 0,
        private val blockedChapterTitle: String? = null,
        private val pageLoadStarted: CountDownLatch? = null,
        private val releasePageLoad: CountDownLatch? = null,
    ) : MangaSourceEngine {
        override val engineId: String = "reader-ui-fixture"
        val loadedChapters = CopyOnWriteArrayList<String>()
        val imageRequests = AtomicInteger()
        val requestedImageUrls = CopyOnWriteArrayList<String>()

        fun pagesFor(chapter: MangaChapter) = (0 until pageCount).map { index ->
            MangaPageRef(index, "${chapter.url}/page-${index + 1}.png")
        }

        override suspend fun test(source: SourceDescriptor): SourceTestReport = error("unused")
        override suspend fun search(source: SourceDescriptor, request: MangaSearchRequest): List<MangaSearchHit> = error("unused")
        override suspend fun loadDetail(source: SourceDescriptor, detailUrl: String): MangaDetail = error("unused")
        override suspend fun loadChapters(source: SourceDescriptor, detail: MangaDetail): List<MangaChapter> = error("unused")
        override suspend fun loadPages(source: SourceDescriptor, chapter: MangaChapter): List<MangaPageRef> {
            loadedChapters += chapter.title
            if (chapter.title == blockedChapterTitle) {
                pageLoadStarted?.countDown()
                if (releasePageLoad?.await(10, TimeUnit.SECONDS) == false) {
                    error("测试章节加载门未及时释放")
                }
            }
            return pagesFor(chapter)
        }

        override suspend fun fetchImage(source: SourceDescriptor, page: MangaPageRef): ByteArray {
            requestedImageUrls += page.imageUrl
            if (imageRequests.incrementAndGet() <= failuresBeforeSuccess) error("临时网络中断")
            val index = page.imageUrl.substringAfterLast("page-").substringBefore(".png").toInt() - 1
            return images.getValue(index)
        }
    }
}
