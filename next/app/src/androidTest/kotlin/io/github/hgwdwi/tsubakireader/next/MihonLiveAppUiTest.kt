package io.github.hgwdwi.tsubakireader.next

import android.util.Log
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hgwdwi.tsubakireader.next.data.ReaderDatabase
import io.github.hgwdwi.tsubakireader.next.reader.MangaReaderStore
import io.github.hgwdwi.tsubakireader.next.reader.MangaReadingMode
import io.github.hgwdwi.tsubakireader.next.runtime.MihonExecutionPolicy
import io.github.hgwdwi.tsubakireader.next.runtime.MihonExtensionRuntime
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Full user-facing GoDa flow. This intentionally installs the approved APK through the app UI,
 * exercises search/detail/chapter/reader/progress, and uninstalls it through the app UI.
 * It must only run on a disposable Android SDK emulator.
 */
@RunWith(AndroidJUnit4::class)
class MihonLiveAppUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun goDaWorksThroughMainActivityAndReaderUi() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue("Live GoDa app UI execution was not explicitly enabled", args.getString("liveAppUi") == "true")
        val packageName = requireNotNull(args.getString("extensionPackage"))
        val approvedSha = requireNotNull(args.getString("extensionSha256")).lowercase()
        val sourceName = requireNotNull(args.getString("sourceName"))
        val keyword = requireNotNull(args.getString("keyword"))
        val expectedTitle = requireNotNull(args.getString("expectedTitle"))
        val chapterTitle = requireNotNull(args.getString("chapterTitle"))

        val context = composeRule.activity.applicationContext
        MihonExecutionPolicy.requireDisposableDebugEmulator(context)
        require(packageName == MihonExecutionPolicy.GODA_PACKAGE_NAME) {
            "This UI acceptance is restricted to the exact approved GoDa package"
        }
        require(approvedSha.matches(Regex("^[0-9a-f]{64}$"))) {
            "A full approved SHA-256 is required"
        }

        val runtime = MihonExtensionRuntime(context)
        val apkFile = File(context.filesDir, "exts/$packageName.ext")
        val readerStore = MangaReaderStore(context)
        val mainList = composeRule.onNodeWithTag("main-list")

        assertFalse("The disposable emulator must start without GoDa installed", apkFile.exists())
        runBlocking {
            readerStore.clearCache()
            readerStore.saveMode(MangaReadingMode.VERTICAL)
        }

        try {
            composeRule.waitUntil(30_000) {
                composeRule.onAllNodesWithText("椿阅 Next")
                    .fetchSemanticsNodes().isNotEmpty()
            }

            // Navigate to Browse > Extensions and load the official catalog.
            composeRule.onNodeWithTag("navigation-tab-browse").performClick()
            mainList.performScrollToNode(hasTestTag("browse-section-extensions"))
            composeRule.onNodeWithTag("browse-section-extensions").performClick()
            composeRule.waitUntil(15_000) {
                composeRule.onAllNodesWithText("Mihon / Keiyoushi 扩展目录")
                    .fetchSemanticsNodes().isNotEmpty()
            }
            mainList.performScrollToNode(hasTestTag("extension-runtime-status"))
            composeRule.waitUntil(30_000) {
                runCatching {
                    assertTagContains("extension-runtime-status", "未发现已安装")
                    true
                }.getOrDefault(false)
            }
            mainList.performScrollToNode(hasTestTag("extension-catalog-load"))
            composeRule.onNodeWithTag("extension-catalog-load").performClick()
            composeRule.waitUntil(90_000) {
                runCatching {
                    assertTagContains("extension-catalog-status", "：读取 ")
                    true
                }.getOrDefault(false)
            }

            // Filter by the exact package, not by a fuzzy display name.
            mainList.performScrollToNode(hasTestTag("extension-catalog-query"))
            waitForTag("extension-catalog-query", 30_000)
            composeRule.onNodeWithTag("extension-catalog-query").performTextInput(packageName)
            val downloadTag = "extension-download-$packageName"
            mainList.performScrollToNode(hasTestTag(downloadTag))
            waitForTag(downloadTag, 30_000)
            composeRule.onNodeWithTag(downloadTag).performClick()

            // Refuse to click the install control unless the UI itself displays the exact approved hash.
            mainList.performScrollToNode(hasTestTag("extension-apk-status"))
            composeRule.waitUntil(90_000) {
                runCatching {
                    assertTagContains("extension-apk-status", "SHA-256 $approvedSha")
                    true
                }.getOrDefault(false)
            }
            assertTagContains("extension-apk-status", "SHA-256 $approvedSha")
            Log.i(TAG, "LIVE_APP_UI_APK_PREPARED package=$packageName sha256=$approvedSha")

            val installTag = "extension-install-$packageName"
            mainList.performScrollToNode(hasTestTag(installTag))
            composeRule.onNodeWithTag(installTag).performClick()

            // The app must show the exact APK identity before the test accepts execution.
            val confirmationDetailsTag = "extension-install-confirmation-details"
            val confirmationText = "extension-install-confirm-$packageName"
            composeRule.waitUntil(15_000) {
                composeRule.onAllNodesWithTag(confirmationDetailsTag)
                    .fetchSemanticsNodes().isNotEmpty()
            }
            val confirmation = textForTag(confirmationDetailsTag)
            assertTrue("Confirmation must identify the exact package", confirmation.contains(packageName))
            assertTrue("Confirmation must identify version 1.6.40", confirmation.contains("1.6.40"))
            assertTrue("Confirmation must identify version code 106040", confirmation.contains("106040"))
            assertTrue("Confirmation must identify extension API 1.6", confirmation.contains("1.6"))
            assertTrue(
                "Confirmation must show the pinned Keiyoushi signer",
                confirmation.contains("9add655a78e96c4ec7a53ef89dccb557cb5d767489fac5e785d671a5a75d4da2")
            )
            assertTrue("Confirmation must show the exact approved APK SHA-256", confirmation.contains(approvedSha))
            composeRule.onNodeWithTag(confirmationText).assertIsEnabled().performClick()
            Log.i(TAG, "LIVE_APP_UI_INSTALL_CONFIRMATION_PASS package=$packageName sha256=$approvedSha")

            mainList.performScrollToNode(hasTestTag("extension-runtime-status"))
            composeRule.waitUntil(90_000) {
                runCatching {
                    assertTagContains("extension-runtime-status", "安装并加载成功")
                    true
                }.getOrDefault(false)
            }

            assertTrue("GoDa private APK was not installed by the app", apkFile.isFile)
            assertEquals("Installed private APK SHA-256 changed", approvedSha, sha256(apkFile))
            val installed = runtime.getInstalledPrivateExtensions().single { it.pkgName == packageName }
            assertEquals("1.6.40", installed.versionName)
            Log.i(TAG, "LIVE_APP_UI_EXTENSION_LOADED package=$packageName version=${installed.versionName} sha256=$approvedSha")

            // Return to Browse > Manga; the newly loaded GoDa source should now be selectable.
            mainList.performScrollToNode(hasTestTag("browse-section-manga"))
            composeRule.onNodeWithTag("browse-section-manga").performClick()
            mainList.performScrollToNode(hasTestTag("manga-source-selector"))
            assertTagContains("manga-source-selector", sourceName)

            // Search and open the exact title through the normal Browse > Manga controls.
            mainList.performScrollToNode(hasTestTag("manga-search-query"))
            val searchField = composeRule.onNodeWithTag("manga-search-query")
            searchField.performTextInput(keyword)
            searchField.assertTextContains(keyword)
            val searchButton = composeRule.onNodeWithTag("manga-search-submit")
            runCatching {
                composeRule.waitUntil(30_000) {
                    runCatching {
                        searchButton.assertIsEnabled()
                        true
                    }.getOrDefault(false)
                }
            }.onFailure { error ->
                throw AssertionError(
                    "GoDa search button never became enabled after extension load",
                    error
                )
            }
            searchButton.assertIsEnabled()
            Log.i(TAG, "LIVE_APP_UI_SEARCH_BUTTON_READY")
            mainList.performScrollToNode(hasTestTag("manga-status-message"))
            val statusBeforeSearch = textForTag("manga-status-message")
            assertTrue(
                "Manga status message is missing from the UI semantics tree",
                statusBeforeSearch != "<missing:manga-status-message>"
            )
            mainList.performScrollToNode(hasTestTag("manga-search-submit"))
            searchButton.performClick()
            val resultTag = "manga-result-$expectedTitle"
            val openResultTag = "manga-result-open-$expectedTitle"
            mainList.performScrollToNode(hasTestTag("manga-status-message"))
            runCatching {
                composeRule.waitUntil(60_000) {
                    val current = textForTag("manga-status-message")
                    current.isNotBlank() &&
                        current != statusBeforeSearch &&
                        current != "正在搜索漫画……"
                }
            }.onFailure { error ->
                throw AssertionError(
                    "Search did not reach a terminal UI status; before='$statusBeforeSearch', after='${textForTag("manga-status-message")}'",
                    error
                )
            }
            val terminalSearchStatus = textForTag("manga-status-message")
            Log.i(TAG, "LIVE_APP_UI_SEARCH_STATUS=$terminalSearchStatus")
            assertTrue(
                "Unexpected terminal manga search status: '$terminalSearchStatus'",
                terminalSearchStatus.startsWith("搜索完成，第 1 页找到")
            )
            Log.i(TAG, "LIVE_APP_UI_SEARCH_PASS title=$expectedTitle")
            mainList.performScrollToNode(hasTestTag(resultTag))
            waitForTag(resultTag, 30_000)
            mainList.performScrollToNode(hasTestTag(openResultTag))
            composeRule.onNodeWithTag(openResultTag).performClick()

            // Wait for detail and chapter retrieval before scrolling to lazy chapter items.
            mainList.performScrollToNode(hasTestTag("manga-status-message"))
            composeRule.waitUntil(60_000) {
                runCatching {
                    assertTagContains("manga-status-message", "章节加载完成，共")
                    true
                }.getOrDefault(false)
            }

            // Open the exact chapter from the app's chapter list.
            val chapterOpenTag = "manga-chapter-open-$chapterTitle"
            mainList.performScrollToNode(hasTestTag(chapterOpenTag))
            waitForTag(chapterOpenTag, 30_000)
            composeRule.onNodeWithTag(chapterOpenTag).performClick()
            waitForReaderPage(1, 11, 90_000)
            assertTrue(composeRule.onAllNodesWithText(expectedTitle).fetchSemanticsNodes().isNotEmpty())
            assertTrue(composeRule.onAllNodesWithText(chapterTitle).fetchSemanticsNodes().isNotEmpty())
            Log.i(TAG, "LIVE_APP_UI_CHAPTER_OPEN_PASS title=$expectedTitle chapter=$chapterTitle pages=11")

            // Exercise the actual reader UI and verify the first three real images render.
            composeRule.onNodeWithText("横向从左到右").performClick()
            composeRule.onNodeWithText("下一页").performClick()
            waitForReaderPage(2, 11, 60_000)
            composeRule.onNodeWithText("下一页").performClick()
            waitForReaderPage(3, 11, 60_000)
            Log.i(TAG, "LIVE_APP_UI_READER_PASS pages=3 mode=LTR")

            // Close and reopen the chapter: page 3 must be restored from the reader progress store.
            composeRule.onNodeWithText("返回").performClick()
            mainList.performScrollToNode(hasTestTag(chapterOpenTag))
            composeRule.onNodeWithTag(chapterOpenTag).performClick()
            waitForReaderPage(3, 11, 90_000)
            Log.i(TAG, "LIVE_APP_UI_PROGRESS_RESTORE_PASS page=3")

            // Return to Browse > Extensions and use the app's own uninstall confirmation.
            composeRule.onNodeWithText("返回").performClick()
            mainList.performScrollToNode(hasTestTag("browse-section-extensions"))
            composeRule.onNodeWithTag("browse-section-extensions").performClick()
            val uninstallTag = "uninstall-extension-$packageName"
            mainList.performScrollToNode(hasTestTag(uninstallTag))
            composeRule.onNodeWithTag(uninstallTag).performClick()
            composeRule.onNodeWithText("确认卸载").performClick()
            mainList.performScrollToNode(hasTestTag("extension-runtime-status"))
            composeRule.waitUntil(60_000) {
                !apkFile.exists() &&
                    runCatching {
                        assertTagContains("extension-runtime-status", "已卸载")
                        true
                    }.getOrDefault(false)
            }

            assertFalse("GoDa private APK remained after UI uninstall", apkFile.exists())
            assertTrue(runtime.getInstalledPrivateExtensions().none { it.pkgName == packageName })
            val retained = runBlocking {
                ReaderDatabase.get(context).sourceDao().getAll()
                    .single { it.classification == "MANGA_MIHO_APK" && it.id.contains(packageName) }
            }
            assertEquals(sourceName, retained.name)
            assertFalse("Uninstalled source must be disabled", retained.enabled)
            assertEquals("EXTENSION_UNAVAILABLE", retained.verificationState)

            // Verify the user-owned shelf row and chapter progress, not merely the source record.
            val retainedReading = runBlocking {
                val db = ReaderDatabase.get(context)
                val work = db.libraryDao().getAllOnce().single {
                    it.sourceId == retained.id && it.title == expectedTitle
                }
                val progress = requireNotNull(
                    db.libraryDao().getChapterProgress(work.id, work.lastChapterUrl)
                )
                work to progress
            }
            val retainedWork = retainedReading.first
            val retainedProgress = retainedReading.second
            assertEquals(chapterTitle, retainedWork.lastChapterTitle)
            assertEquals(2, retainedWork.page) // zero-based third page
            assertEquals(11, retainedWork.pageCount)
            assertEquals(chapterTitle, retainedProgress.chapterTitle)
            assertEquals(2, retainedProgress.page)
            assertEquals(11, retainedProgress.pageCount)
            assertFalse(retainedProgress.completed)
            Log.i(TAG, "LIVE_APP_UI_UNINSTALL_PASS apk_deleted=PASS history_retained=PASS page=3 disabled=PASS")
        } finally {
            // Safety cleanup also runs if an assertion or UI interaction fails.
            composeRule.waitForIdle()
            if (apkFile.exists()) {
                runBlocking { runtime.uninstallPrivateExtension(packageName) }
            }
            runBlocking {
                readerStore.saveMode(MangaReadingMode.VERTICAL)
                readerStore.clearCache()
            }
            context.cacheDir.listFiles()
                ?.filter { it.isFile && it.extension == "apk" }
                ?.forEach { it.delete() }
        }
    }

    private fun textForTag(tag: String): String {
        val nodes = composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes()
        if (nodes.isEmpty()) return "<missing:$tag>"
        return nodes.joinToString(" ") { node ->
            node.config[SemanticsProperties.Text].joinToString(" ") { value -> value.text }
        }
    }

    private fun assertTagContains(tag: String, expected: String) {
        val nodes = composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes()
        assertTrue("Missing UI status node: $tag", nodes.isNotEmpty())
        val actual = nodes.joinToString(" ") { node ->
            node.config[SemanticsProperties.Text].joinToString(" ") { value -> value.text }
        }
        assertTrue("Expected '$expected' in '$actual' for $tag", actual.contains(expected))
    }

    private fun waitForTag(tag: String, timeoutMs: Long) {
        composeRule.waitUntil(timeoutMs) {
            composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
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

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") {
            (it.toInt() and 0xff).toString(16).padStart(2, '0')
        }
    }

    private companion object {
        const val TAG = "MangaAcceptance"
    }
}
