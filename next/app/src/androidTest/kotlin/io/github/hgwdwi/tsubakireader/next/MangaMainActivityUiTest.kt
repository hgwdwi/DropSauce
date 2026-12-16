package io.github.hgwdwi.tsubakireader.next

import android.graphics.Bitmap
import android.util.Log
import android.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hgwdwi.tsubakireader.next.data.ReaderDatabase
import io.github.hgwdwi.tsubakireader.next.data.MangaReaderResumeEntity
import io.github.hgwdwi.tsubakireader.next.reader.MangaReaderStore
import io.github.hgwdwi.tsubakireader.next.reader.MangaOfflineChapterStore
import io.github.hgwdwi.tsubakireader.next.reader.MangaReadingMode
import io.github.hgwdwi.tsubakireader.next.source.MangaSourcePackImporter
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URI
import java.util.concurrent.Executors
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

/**
 * Full MainActivity-to-reader flow using a deterministic localhost native manga source.
 * The debug-only network policy permits cleartext only for localhost; release builds are unchanged.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class MangaMainActivityUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun builtInCopyAndRelaSourcesAreSeededDisabledUntilTheirOwnAcceptancePasses() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = ReaderDatabase.get(context)
        val expected = io.github.hgwdwi.tsubakireader.next.source.NativeCopyApiMangaSourcePresets.records()

        composeRule.waitUntil(30_000) {
            runBlocking {
                val savedIds = database.sourceDao().getAll().map { it.id }.toSet()
                expected.all { it.id in savedIds }
            }
        }
        val saved = runBlocking {
            val rows = database.sourceDao().getAll()
            expected.map { preset -> rows.single { it.id == preset.id } }
        }
        assertEquals(listOf("拷贝漫画（原生）", "热辣漫画（原生）"), saved.map { it.name })
        assertTrue("Built-in native manga sources must start disabled", saved.all { !it.enabled })
        assertTrue(
            "Built-in native manga sources must start unverified",
            saved.all { it.verificationState == "IMPORTED_UNVERIFIED" }
        )
        Log.i("MangaAcceptance", "BUILTIN_COPY_RELA_SEED_PASS count=2 enabled=0 verification=IMPORTED_UNVERIFIED")
    }

    @Test
    fun builtInNativeApiSourcesAreClearlyIdentifiedInSourceManager() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = ReaderDatabase.get(context)
        val expected = io.github.hgwdwi.tsubakireader.next.source.NativeCopyApiMangaSourcePresets.records()
        composeRule.waitUntil(30_000) {
            runBlocking {
                val ids = database.sourceDao().getAll().map { it.id }.toSet()
                expected.all { it.id in ids }
            }
        }

        composeRule.onNodeWithTag("navigation-tab-browse").performClick()
        val mainList = composeRule.onNodeWithTag("main-list")
        mainList.performScrollToNode(hasTestTag("browse-section-sources"))
        composeRule.onNodeWithTag("browse-section-sources").performClick()

        val copy = expected.first()
        mainList.performScrollToNode(hasTestTag("novel-source-${copy.id}"))
        composeRule.onNodeWithTag("novel-source-${copy.id}").fetchSemanticsNode()
        composeRule.onNodeWithText("拷贝漫画专用原生 API 引擎 · 不运行第三方扩展 APK").fetchSemanticsNode()

        val rela = expected.last()
        mainList.performScrollToNode(hasTestTag("novel-source-${rela.id}"))
        composeRule.onNodeWithTag("novel-source-${rela.id}").fetchSemanticsNode()
        composeRule.onNodeWithText("热辣漫画专用原生 API 引擎 · 不运行第三方扩展 APK").fetchSemanticsNode()
        Log.i("MangaAcceptance", "BUILTIN_COPY_RELA_SOURCE_MANAGER_UI_PASS labels=2 native_engine=YES")
    }

    @Test
    fun builtInShenshiSourceIsSeededDisabledUntilItsOwnAcceptancePasses() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = ReaderDatabase.get(context)
        val preset = io.github.hgwdwi.tsubakireader.next.source.ShenshiNativeSourcePreset.record()

        composeRule.waitUntil(30_000) {
            runBlocking { database.sourceDao().getAll().any { it.id == preset.id } }
        }
        val saved = runBlocking {
            database.sourceDao().getAll().single { it.id == preset.id }
        }
        assertEquals("MANGA_NATIVE_JSON", saved.classification)
        assertEquals("SHENSHI_NATIVE_V1", saved.ruleCompatibility)
        assertFalse("Built-in Shenshi source must start disabled", saved.enabled)
        assertEquals("IMPORTED_UNVERIFIED", saved.verificationState)
        Log.i("MangaAcceptance", "BUILTIN_SHENSHI_SEED_PASS enabled=0 verification=IMPORTED_UNVERIFIED")
    }

    @Test
    fun builtInShenshiSourceIsClearlyIdentifiedInSourceManager() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = ReaderDatabase.get(context)
        val preset = io.github.hgwdwi.tsubakireader.next.source.ShenshiNativeSourcePreset.record()

        composeRule.waitUntil(30_000) {
            runBlocking { database.sourceDao().getAll().any { it.id == preset.id } }
        }
        composeRule.onNodeWithTag("navigation-tab-browse").performClick()
        val mainList = composeRule.onNodeWithTag("main-list")
        mainList.performScrollToNode(hasTestTag("browse-section-sources"))
        composeRule.onNodeWithTag("browse-section-sources").performClick()
        mainList.performScrollToNode(hasTestTag("novel-source-${preset.id}"))
        composeRule.onNodeWithTag("novel-source-${preset.id}").fetchSemanticsNode()
        composeRule.onNodeWithText("绅士漫画专用原生 HTML 引擎 · 不运行第三方扩展 APK")
            .fetchSemanticsNode()
        Log.i("MangaAcceptance", "BUILTIN_SHENSHI_SOURCE_MANAGER_UI_PASS native_engine=YES")
    }

    @Test
    fun mangaAcceptanceToolsLiveInSourceManagerAndUseChineseStatusLabels() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = ReaderDatabase.get(context)
        val expected = io.github.hgwdwi.tsubakireader.next.source.NativeCopyApiMangaSourcePresets.records()

        composeRule.waitUntil(30_000) {
            runBlocking {
                val savedIds = database.sourceDao().getAll().map { it.id }.toSet()
                expected.all { it.id in savedIds }
            }
        }

        composeRule.onNodeWithTag("navigation-tab-browse").performClick()
        val mainList = composeRule.onNodeWithTag("main-list")
        mainList.performScrollToNode(hasTestTag("browse-section-manga"))
        composeRule.onNodeWithTag("browse-section-manga").performClick()
        mainList.performScrollToNode(hasTestTag("manga-source-selector"))
        assertTrue(
            "Acceptance diagnostics must not clutter the manga discovery screen",
            composeRule.onAllNodesWithTag("manga-acceptance-tools-toggle").fetchSemanticsNodes().isEmpty()
        )

        mainList.performScrollToNode(hasTestTag("browse-section-sources"))
        composeRule.onNodeWithTag("browse-section-sources").performClick()
        mainList.performScrollToNode(hasTestTag("manga-acceptance-tools-toggle"))
        assertTrue(
            "Manga source acceptance form must be collapsed by default",
            composeRule.onAllNodesWithTag("manga-acceptance-source-selector").fetchSemanticsNodes().isEmpty()
        )
        composeRule.onNodeWithTag("manga-acceptance-tools-toggle").performClick()
        composeRule.onNodeWithTag("manga-acceptance-source-selector").fetchSemanticsNode()
        composeRule.onNodeWithTag("manga-acceptance-keyword").fetchSemanticsNode()
        composeRule.onNodeWithTag("manga-acceptance-title").fetchSemanticsNode()
        composeRule.onNodeWithTag("manga-acceptance-chapter").fetchSemanticsNode()
        composeRule.onNodeWithTag("manga-acceptance-submit").fetchSemanticsNode()
        captureScreenshot("manga-source-acceptance-manager")

        mainList.performScrollToNode(hasTestTag("novel-source-${expected.first().id}"))
        val statusText = composeRule.onNodeWithTag("source-status-${expected.first().id}")
            .fetchSemanticsNode().config[SemanticsProperties.Text].joinToString("") { it.text }
        assertTrue("Expected the seeded novel source to remain unverified", statusText.contains("待完整验收"))
    }

    @Test
    fun zz_nativeSourceFlowsThroughSearchDetailReaderAndProgressResume() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = ReaderDatabase.get(context)
        val server = MangaFixtureServer(listOf(png(Color.RED), png(Color.GREEN), png(Color.BLUE)))
        val sourceName = "UI Fixture Manga ${server.port}"
        val chapterUrl = server.baseUrl + "chapter/1"
        val readerStore = MangaReaderStore(context)
        val offlineStore = MangaOfflineChapterStore(context)
        val processDeathPhase = InstrumentationRegistry.getArguments()
            .getString("mangaProcessDeathPhase")
        var sourceId: String? = null
        var offlineChapterKey: String? = null

        runBlocking {
            readerStore.saveMode(MangaReadingMode.VERTICAL)
            readerStore.clearCache()
        }

        fun savedProgress() = runBlocking {
            val work = database.libraryDao().getAllOnce().firstOrNull {
                it.sourceId == sourceId && it.title == "Fixture Manga"
            } ?: return@runBlocking null
            database.libraryDao().getChapterProgress(work.id, chapterUrl)
        }

        try {
            val pack = """
                [
                  {
                    "schema": "tsubaki-manga-source",
                    "schemaVersion": "1",
                    "name": "$sourceName",
                    "baseUrl": "${server.baseUrl}",
                    "search": {
                      "url": "/search?q={{keyword}}&page={{page}}",
                      "itemSelector": "a.result",
                      "title": ".title@text",
                      "detailUrl": "@href",
                      "latestChapter": ".latest@text"
                    },
                    "detail": {
                      "title": "h1@text",
                      "description": ".summary@text"
                    },
                    "chapters": {
                      "itemSelector": "a.chapter",
                      "title": "@text",
                      "url": "@href"
                    },
                    "pages": {
                      "itemSelector": "img.page",
                      "imageUrl": "@src"
                    }
                  }
                ]
            """.trimIndent()
            val importReport = runBlocking {
                MangaSourcePackImporter.import(
                    ByteArrayInputStream(pack.encodeToByteArray()),
                    database.sourceDao()
                )
            }
            assertEquals("Exactly one fixture source must be imported", 1, importReport.imported)
            val source = runBlocking {
                database.sourceDao().getAll().single { it.name == sourceName }
            }
            sourceId = source.id

            val mainList = composeRule.onNodeWithTag("main-list")
            composeRule.onNodeWithTag("navigation-tab-browse").performClick()
            mainList.performScrollToNode(hasTestTag("browse-section-manga"))
            composeRule.onNodeWithTag("browse-section-manga").performClick()
            // LazyColumn composes distant items only after the list scrolls to them.
            // Do not wait for the selector node before making it visible.
            mainList.performScrollToNode(hasTestTag("manga-source-selector"))
            composeRule.waitUntil(20_000) {
                composeRule.onAllNodesWithTag("manga-source-selector").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.waitUntil(30_000) {
                runCatching {
                    composeRule.onNodeWithTag("manga-source-selector").assertIsEnabled()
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
            composeRule.onNodeWithTag("manga-search-query").performTextInput("Fixture")
            mainList.performScrollToNode(hasTestTag("manga-search-submit"))
            composeRule.onNodeWithTag("manga-search-submit").performClick()
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithTag("manga-status-message").fetchSemanticsNodes().isNotEmpty()
            }

            mainList.performScrollToNode(hasTestTag("manga-status-message"))
            composeRule.waitUntil(30_000) {
                textForTag("manga-status-message").contains("搜索完成，第 1 页找到 30 条")
            }

            val resultCardTag = "manga-result-Fixture Manga"
            mainList.performScrollToNode(hasTestTag(resultCardTag))
            composeRule.onNodeWithTag(resultCardTag).fetchSemanticsNode()
            composeRule.onNodeWithTag("$resultCardTag-cover-placeholder", useUnmergedTree = true).fetchSemanticsNode()
            captureScreenshot("manga-search-results")

            val resultTag = "manga-result-open-Fixture Manga"
            mainList.performScrollToNode(hasTestTag(resultTag))
            composeRule.onNodeWithTag(resultTag).performClick()
            mainList.performScrollToNode(hasTestTag("manga-status-message"))
            composeRule.waitUntil(30_000) {
                textForTag("manga-status-message").contains("章节加载完成，共 1 章")
            }

            mainList.performScrollToNode(hasTestTag("chapter-section-heading-章节目录"))
            composeRule.onNodeWithTag("chapter-section-heading-章节目录").fetchSemanticsNode()
            mainList.performScrollToNode(hasTestTag("manga-detail-panel"))
            composeRule.onNodeWithTag("manga-detail-panel").fetchSemanticsNode()
            composeRule.onNodeWithTag("manga-detail-title").fetchSemanticsNode()
            composeRule.onNodeWithTag("manga-detail-description").fetchSemanticsNode()
            composeRule.onNodeWithTag("manga-detail-cover-placeholder").fetchSemanticsNode()
            composeRule.onNodeWithTag("manga-detail-favorite").fetchSemanticsNode()

            // Opening the detail panel creates an in-memory LibraryWork; the DB row is
            // committed when reading progress is first recorded. Resolve the exact fixture
            // detail URL here rather than assuming the work has already been persisted.
            val detailUrl = URI(source.sourceUrl).resolve("/comic/fixture?item=1").toString()
            offlineChapterKey = offlineStore.chapterKey(
                source.id, source.sourcePackHash, detailUrl, chapterUrl
            )
            val offlineTag = "manga-chapter-offline-第1话"
            mainList.performScrollToNode(hasTestTag(offlineTag))
            composeRule.onNodeWithTag(offlineTag).performClick()
            composeRule.waitUntil(30_000) {
                composeRule.onAllNodesWithText("离线可读").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.waitUntil(30_000) {
                composeRule.onAllNodesWithContentDescription("删除离线副本")
                    .fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue("The complete chapter must be persisted before reading",
                offlineStore.isDownloaded(offlineChapterKey!!))

            // Stop the fixture server. Opening and reading this chapter must now use only
            // the saved page-reference manifest and the persistent image files.
            server.close()
            val chapterTag = "manga-chapter-open-第1话"
            mainList.performScrollToNode(hasTestTag(chapterTag))
            composeRule.onNodeWithTag(chapterTag).performClick()
            waitForReaderPage(1, 3, 30_000)

            composeRule.onNodeWithText("横向从左到右").performScrollTo().performClick()
            composeRule.onNodeWithText("上一页").assertIsNotEnabled()
            composeRule.onNodeWithText("缩放 1×").performClick()
            composeRule.onNodeWithText("缩放 2×").assertIsEnabled()
            composeRule.onNodeWithText("下一页").performClick()
            waitForReaderPage(2, 3, 30_000)
            composeRule.waitUntil(30_000) {
                savedProgress()?.page == 1 && savedProgress()?.completed == false
            }

            // Page movement resets zoom, and reverse movement must persist the actual page.
            composeRule.onNodeWithText("缩放 1×").assertIsEnabled()
            composeRule.onNodeWithText("上一页").performClick()
            waitForReaderPage(1, 3, 30_000)
            composeRule.waitUntil(30_000) {
                savedProgress()?.page == 0 && savedProgress()?.completed == false
            }
            composeRule.onNodeWithText("上一页").assertIsNotEnabled()
            composeRule.onNodeWithText("下一页").performClick()
            waitForReaderPage(2, 3, 30_000)
            composeRule.waitUntil(30_000) {
                savedProgress()?.page == 1 && savedProgress()?.completed == false
            }
            composeRule.waitUntil(30_000) {
                runBlocking {
                    val resume = database.mangaReaderResumeDao().get()
                    resume?.active == true && resume.page == 1 && resume.chapterUrl == chapterUrl
                }
            }

            if (processDeathPhase == "prepare") {
                Log.i(
                    "MangaAcceptance",
                    "MANGA_FORCE_STOP_PREPARED source=${source.id} chapter=$chapterUrl page=1 mode=LTR offline=YES"
                )
                return
            }

            // Recreate the real Activity as Android does for an orientation/configuration change.
            // The session graph is retained by ViewModel; the page index remains persisted on disk.
            composeRule.activityRule.scenario.recreate()
            waitForReaderPage(2, 3, 30_000)
            assertEquals("Library progress must survive Activity recreation", 1, savedProgress()?.page)

            // Simulate loss of every in-memory reader object, then recreate the Activity.
            // Startup must rebuild the session from the Room resume record and offline manifest.
            val retained = ViewModelProvider(composeRule.activity)[MangaReaderRetainedState::class.java]
            retained.mangaReaderSession.value = null
            retained.mangaResumePage.value = null
            retained.mangaWork.value = null
            retained.selectedMangaSourceId.value = ""
            retained.selectedMangaDetail.value = null
            retained.mangaChapters.value = emptyList()
            composeRule.activityRule.scenario.recreate()
            waitForReaderPage(2, 3, 30_000)
            assertEquals(MangaReadingMode.LTR, readerStore.mode())
            val processRestoreRecord = runBlocking { database.mangaReaderResumeDao().get() }
            assertTrue(processRestoreRecord?.active == true)
            assertEquals(1, processRestoreRecord?.page)
            assertEquals("LTR", processRestoreRecord?.readingMode)
            Log.i("MangaAcceptance", "MANGA_PROCESS_RESUME_REBUILD_PASS page=2 mode=LTR offline=YES")

            // Close and reopen through the app's chapter list; the second page must be restored.
            composeRule.onNodeWithText("返回").performClick()
            composeRule.waitUntil(10_000) {
                runBlocking { database.mangaReaderResumeDao().get()?.active == false }
            }
            mainList.performScrollToNode(hasTestTag(chapterTag))
            composeRule.onNodeWithTag(chapterTag).performClick()
            waitForReaderPage(2, 3, 30_000)

            // Switching direction must retain the logical page. In RTL, a rightward
            // swipe advances the chapter and a leftward swipe returns to the prior page.
            composeRule.onNodeWithText("横向从右到左").performScrollTo().performClick()
            waitForReaderPage(2, 3, 30_000)
            assertEquals(MangaReadingMode.RTL, readerStore.mode())
            composeRule.onNodeWithContentDescription("第 2 页").performTouchInput { swipeRight() }
            waitForReaderPage(3, 3, 30_000)
            composeRule.waitUntil(30_000) { savedProgress()?.page == 2 }
            composeRule.onNodeWithContentDescription("第 3 页").performTouchInput { swipeLeft() }
            waitForReaderPage(2, 3, 30_000)
            composeRule.waitUntil(30_000) { savedProgress()?.page == 1 }

            composeRule.onNodeWithText("横向从左到右").performScrollTo().performClick()
            waitForReaderPage(2, 3, 30_000)
            assertEquals(MangaReadingMode.LTR, readerStore.mode())
            Log.i("MangaAcceptance", "MANGA_RTL_GESTURE_MODE_SWITCH_PASS")

            composeRule.onNodeWithText("下一页").performClick()
            waitForReaderPage(3, 3, 30_000)
            composeRule.waitUntil(30_000) {
                savedProgress()?.page == 2 && savedProgress()?.completed == true
            }

            composeRule.onNodeWithText("下一页").assertIsNotEnabled()
            Log.i("MangaAcceptance", "MANGA_PAGE_BOUNDARY_REVERSE_ZOOM_PASS pages=3")

            val finalProgress = savedProgress()
            assertEquals(2, finalProgress?.page)
            assertEquals(3, finalProgress?.pageCount)
            assertTrue(finalProgress?.completed == true)

            // Remove the evictable reader cache so the manager-open path must read the
            // persistent offline chapter files, not images left by the earlier session.
            runBlocking { readerStore.clearCache() }

            // The Browse > Manga section exposes the saved chapter independently of the active source
            // and can remove it without touching the library/progress record.
            composeRule.onNodeWithText("返回").performClick()
            mainList.performScrollToNode(hasTestTag("manga-offline-manager-toggle"))
            composeRule.onNodeWithTag("manga-offline-manager-toggle").performClick()
            val savedKey = offlineChapterKey ?: error("offline chapter key was not captured")
            val savedItemTag = "manga-offline-item-$savedKey"
            composeRule.waitUntil(30_000) {
                composeRule.onAllNodesWithTag(savedItemTag).fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue(composeRule.onAllNodesWithText("Fixture Manga").fetchSemanticsNodes().isNotEmpty())

            // The manager can open the saved chapter without using the source engine.
            composeRule.onNodeWithTag("manga-offline-open-$savedKey").performClick()
            waitForReaderPage(3, 3, 30_000)
            composeRule.onNodeWithText("返回").performClick()
            mainList.performScrollToNode(hasTestTag("manga-offline-manager-toggle"))

            composeRule.onNodeWithTag("manga-offline-delete-$savedKey").performClick()
            composeRule.waitUntil(30_000) {
                composeRule.onAllNodesWithTag(savedItemTag).fetchSemanticsNodes().isEmpty()
            }
        } finally {
            runCatching { composeRule.waitForIdle() }
            if (processDeathPhase != "prepare") {
                runBlocking {
                    sourceId?.let { id ->
                        database.libraryDao().getAllOnce()
                            .filter { it.sourceId == id }
                            .forEach { database.libraryDao().delete(it.id) }
                        database.sourceDao().deleteById(id)
                    }
                    offlineChapterKey?.let { offlineStore.delete(it) }
                    database.mangaReaderResumeDao().delete()
                    readerStore.saveMode(MangaReadingMode.VERTICAL)
                    readerStore.clearCache()
                }
            } else {
                Log.i("MangaAcceptance", "MANGA_FORCE_STOP_FIXTURE_PRESERVED=YES")
            }
            server.close()
        }
    }


    @Test
    fun zz_startupRestoreRetriesAfterFailedManualChapterOpen() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = ReaderDatabase.get(context)
        val server = MangaFixtureServer(
            listOf(png(Color.RED), png(Color.GREEN), png(Color.BLUE)),
            blockedPath = "/chapter/1",
            includeSecondChapter = true,
        )
        val sourceName = "UI Restore Retry Fixture ${server.port}"
        val chapterOneUrl = server.baseUrl + "chapter/1"
        val chapterTwoUrl = server.baseUrl + "chapter/2"
        val triggerName = "fail_manual_chapter_two"
        val builtinSourceId = io.github.hgwdwi.tsubakireader.next.source
            .NativeCopyApiMangaSourcePresets.records().first().id
        var sourceId: String? = null

        try {
            val pack = """
                [
                  {
                    "schema": "tsubaki-manga-source",
                    "schemaVersion": "1",
                    "name": "$sourceName",
                    "baseUrl": "${server.baseUrl}",
                    "search": {
                      "url": "/search?q={{keyword}}&page={{page}}",
                      "itemSelector": "a.result",
                      "title": ".title@text",
                      "detailUrl": "@href",
                      "latestChapter": ".latest@text"
                    },
                    "detail": {
                      "title": "h1@text",
                      "description": ".summary@text"
                    },
                    "chapters": {
                      "itemSelector": "a.chapter",
                      "title": "@text",
                      "url": "@href"
                    },
                    "pages": {
                      "itemSelector": "img.page",
                      "imageUrl": "@src"
                    }
                  }
                ]
            """.trimIndent()
            val imported = runBlocking {
                MangaSourcePackImporter.import(
                    ByteArrayInputStream(pack.encodeToByteArray()),
                    database.sourceDao(),
                )
            }
            assertEquals(1, imported.imported)
            val source = runBlocking {
                database.sourceDao().getAll().single { it.name == sourceName }
            }
            sourceId = source.id

            val mainList = composeRule.onNodeWithTag("main-list")
            composeRule.onNodeWithTag("navigation-tab-browse").performClick()
            mainList.performScrollToNode(hasTestTag("browse-section-manga"))
            composeRule.onNodeWithTag("browse-section-manga").performClick()
            mainList.performScrollToNode(hasTestTag("manga-source-selector"))
            composeRule.onNodeWithTag("manga-source-selector").performClick()
            composeRule.waitUntil(20_000) {
                composeRule.onAllNodesWithTag("manga-source-option-${source.id}")
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("manga-source-option-${source.id}").performClick()

            mainList.performScrollToNode(hasTestTag("manga-search-query"))
            composeRule.onNodeWithTag("manga-search-query").performTextInput("Fixture")
            mainList.performScrollToNode(hasTestTag("manga-search-submit"))
            composeRule.onNodeWithTag("manga-search-submit").performClick()
            composeRule.waitUntil(30_000) {
                textForTag("manga-status-message").contains("搜索完成，第 1 页找到 30 条")
            }
            mainList.performScrollToNode(hasTestTag("manga-result-open-Fixture Manga"))
            composeRule.onNodeWithTag("manga-result-open-Fixture Manga").performClick()
            composeRule.waitUntil(30_000) {
                textForTag("manga-status-message").contains("章节加载完成，共 2 章")
            }

            val detailUrl = URI(source.sourceUrl).resolve("/comic/fixture?item=1").toString()
            val pending = MangaReaderResumeEntity(
                id = 1,
                workId = null,
                sourceId = source.id,
                sourceName = source.name,
                sourceRevision = source.sourcePackHash,
                bookKey = detailUrl,
                bookTitle = "Fixture Manga",
                chapterUrl = chapterOneUrl,
                chapterTitle = "第1话",
                chapterOrder = 0,
                page = 1,
                readingMode = "LTR",
                active = true,
                updatedAtEpochMs = System.currentTimeMillis(),
            )
            runBlocking { database.mangaReaderResumeDao().begin(pending) }

            // Changing the source list re-triggers startup restoration. The first chapter-page
            // request is held so a manual open can supersede the in-flight restoration.
            runBlocking { database.sourceDao().setEnabled(builtinSourceId, true) }
            composeRule.waitUntil(30_000) { server.blockedRequestStarted.count == 0L }

            database.openHelper.writableDatabase.execSQL(
                """
                CREATE TRIGGER $triggerName
                BEFORE INSERT ON manga_reader_resume
                WHEN NEW.chapterUrl = '$chapterTwoUrl'
                BEGIN
                    SELECT RAISE(ABORT, 'injected manual chapter open failure');
                END
                """.trimIndent()
            )

            mainList.performScrollToNode(hasTestTag("manga-chapter-open-第2话"))
            composeRule.onNodeWithTag("manga-chapter-open-第2话").performClick()
            composeRule.waitUntil(30_000) {
                textForTag("manga-status-message").contains("injected manual chapter open failure")
            }

            // The failed manual open must release mangaBusy. That state transition restarts the
            // still-active startup restore, which must recover chapter one at its saved page.
            server.releaseBlockedRequest.countDown()
            waitForReaderPage(2, 3, 30_000)
            composeRule.waitUntil(30_000) {
                textForTag("manga-status-message").contains("已恢复上次漫画阅读位置")
            }
            val restored = runBlocking { database.mangaReaderResumeDao().get() }
            assertTrue(restored?.active == true)
            assertEquals(chapterOneUrl, restored?.chapterUrl)
            assertEquals(1, restored?.page)
            Log.i("MangaAcceptance", "MANGA_STARTUP_RESTORE_RETRY_AFTER_MANUAL_OPEN_FAILURE_PASS page=2")

        } finally {
            server.releaseBlockedRequest.countDown()
            runCatching { composeRule.waitForIdle() }
            runCatching { database.openHelper.writableDatabase.execSQL("DROP TRIGGER IF EXISTS $triggerName") }
            runCatching { composeRule.onNodeWithText("返回").performClick() }
            runBlocking {
                sourceId?.let { id ->
                    database.libraryDao().getAllOnce()
                        .filter { it.sourceId == id }
                        .forEach { database.libraryDao().delete(it.id) }
                    database.sourceDao().deleteById(id)
                }
                database.mangaReaderResumeDao().delete()
                database.sourceDao().setEnabled(builtinSourceId, false)
            }
            server.close()
        }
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

    private fun textForTag(tag: String): String {
        val nodes = composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes()
        if (nodes.isEmpty()) return ""
        return nodes.joinToString(" ") { node ->
            node.config[SemanticsProperties.Text].joinToString(" ") { it.text }
        }
    }

    private fun waitForReaderPage(page: Int, total: Int, timeoutMs: Long) {
        composeRule.waitUntil(timeoutMs) {
            composeRule.onAllNodesWithContentDescription("第 $page 页")
                .fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithText("$page / $total")
                    .fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun png(color: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(320, 480, Bitmap.Config.ARGB_8888)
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

    private class MangaFixtureServer(
        private val images: List<ByteArray>,
        private val blockedPath: String? = null,
        private val includeSecondChapter: Boolean = false,
    ) : Closeable {
        val blockedRequestStarted = CountDownLatch(1)
        val releaseBlockedRequest = CountDownLatch(1)
        private val blockFirstRequest = AtomicBoolean(blockedPath != null)
        private val server = ServerSocket(0, 16, InetAddress.getByName("localhost"))
        private val acceptor = Executors.newSingleThreadExecutor { task ->
            Thread(task, "manga-fixture-accept").apply { isDaemon = true }
        }
        private val workers = Executors.newCachedThreadPool { task ->
            Thread(task, "manga-fixture-client").apply { isDaemon = true }
        }

        val port: Int get() = server.localPort
        val baseUrl: String get() = "http://localhost:$port/"

        init {
            acceptor.execute {
                while (!server.isClosed) {
                    try {
                        val client = server.accept()
                        workers.execute { respond(client) }
                    } catch (_: SocketException) {
                        break
                    }
                }
            }
        }

        private fun respond(client: Socket) {
            client.use { socket ->
                socket.soTimeout = 10_000
                val reader = socket.getInputStream().bufferedReader(Charsets.US_ASCII)
                val requestLine = reader.readLine() ?: return
                while (true) {
                    val header = reader.readLine() ?: break
                    if (header.isEmpty()) break
                }
                val target = requestLine.split(" ").getOrNull(1).orEmpty()
                val path = runCatching { URI(target).path }.getOrDefault(target.substringBefore('?'))
                if (path == blockedPath && blockFirstRequest.compareAndSet(true, false)) {
                    blockedRequestStarted.countDown()
                    releaseBlockedRequest.await(20, TimeUnit.SECONDS)
                }
                val response = when (path) {
                    "/search" -> Triple(
                        "200 OK",
                        "text/html; charset=utf-8",
                        buildString {
                            append("<html><body>")
                            repeat(30) { index ->
                                val title = if (index == 0) "Fixture Manga" else "Fixture Manga ${index + 1}"
                                append(
                                    """<a class="result" href="/comic/fixture?item=${index + 1}">""" +
                                        """<span class="title">${title}</span>""" +
                                        """<span class="latest">第1话</span></a>"""
                                )
                            }
                            append("</body></html>")
                        }.encodeToByteArray()
                    )
                    "/comic/fixture" -> Triple(
                        "200 OK",
                        "text/html; charset=utf-8",
                        """
                            <html><body>
                              <h1>Fixture Manga</h1>
                              <p class="summary">本地端到端测试漫画</p>
                              <a class="chapter" href="/chapter/1">第1话</a>
                              ${if (includeSecondChapter) """<a class="chapter" href="/chapter/2">第2话</a>""" else ""}
                            </body></html>
                        """.trimIndent().encodeToByteArray()
                    )
                    "/chapter/1", "/chapter/2" -> Triple(
                        "200 OK",
                        "text/html; charset=utf-8",
                        """
                            <html><body>
                              <img class="page" src="/img/1.png"/>
                              <img class="page" src="/img/2.png"/>
                              <img class="page" src="/img/3.png"/>
                            </body></html>
                        """.trimIndent().encodeToByteArray()
                    )
                    else -> {
                        val index = path.substringAfterLast("/img/").substringBefore(".png")
                            .toIntOrNull()?.minus(1)
                        if (index != null && index in images.indices) {
                            Triple("200 OK", "image/png", images[index])
                        } else {
                            Triple("404 Not Found", "text/plain; charset=utf-8", "not found".encodeToByteArray())
                        }
                    }
                }
                val output = socket.getOutputStream()
                val headers = "HTTP/1.1 ${response.first}\r\n" +
                    "Content-Type: ${response.second}\r\n" +
                    "Content-Length: ${response.third.size}\r\n" +
                    "Connection: close\r\n\r\n"
                output.write(headers.toByteArray(Charsets.US_ASCII))
                output.write(response.third)
                output.flush()
            }
        }

        override fun close() {
            releaseBlockedRequest.countDown()
            runCatching { server.close() }
            acceptor.shutdownNow()
            workers.shutdownNow()
        }
    }
}
