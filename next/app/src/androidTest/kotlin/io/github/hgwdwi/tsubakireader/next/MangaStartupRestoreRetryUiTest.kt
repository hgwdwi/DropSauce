package io.github.hgwdwi.tsubakireader.next

import android.graphics.Bitmap
import android.graphics.Color
import android.util.Log
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hgwdwi.tsubakireader.next.data.MangaReaderResumeEntity
import io.github.hgwdwi.tsubakireader.next.data.ReaderDatabase
import io.github.hgwdwi.tsubakireader.next.source.MangaSourcePackImporter
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URI
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MangaStartupRestoreRetryUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun startupRestoreRetriesAfterFailedManualChapterOpen() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = ReaderDatabase.get(context)
        val server = RestoreRetryFixtureServer(
            listOf(png(Color.RED), png(Color.GREEN), png(Color.BLUE)),
            blockedPath = "/chapter/1",
        )
        val sourceName = "UI Restore Retry Fixture ${server.port}"
        val chapterOneUrl = server.baseUrl + "chapter/1"
        val chapterTwoUrl = server.baseUrl + "chapter/2"
        val triggerName = "fail_manual_chapter_two"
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
            var source = runBlocking {
                database.sourceDao().getAll().single { it.name == sourceName }
            }
            sourceId = source.id

            // This local fixture is pre-accepted so startup restore exercises the online engine
            // path. Production imports still remain disabled until their own five-stage pass.
            source = source.copy(
                enabled = true,
                verificationState = "MANGA_ACCEPTANCE_PASSED",
                mangaAcceptanceJson = "{}",
            )
            runBlocking { database.sourceDao().updateRecords(listOf(source)) }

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

            // Invalidate the source Flow without changing its enabled state. This re-runs the
            // startup effect after the active resume row has been written.
            runBlocking {
                database.sourceDao().updateVerificationState(source.id, "MANGA_ACCEPTANCE_FAILED")
            }
            composeRule.waitUntil(30_000) { server.blockedRequestStarted.count == 0L }

            database.openHelper.writableDatabase.execSQL(
                """
                CREATE TRIGGER $triggerName
                BEFORE INSERT ON manga_reader_resume
                WHEN NEW.chapterUrl LIKE '%/chapter/2%'
                BEGIN
                    SELECT RAISE(ABORT, 'injected manual chapter open failure');
                END
                """.trimIndent()
            )

            val triggerCount = database.openHelper.writableDatabase.query(
                "SELECT COUNT(*) FROM sqlite_master WHERE type='trigger' AND name=?",
                arrayOf(triggerName),
            ).use { cursor ->
                check(cursor.moveToFirst())
                cursor.getInt(0)
            }
            assertEquals("The injected chapter-open failure trigger must be installed", 1, triggerCount)

            mainList.performScrollToNode(hasTestTag("manga-chapter-open-第2话"))
            val chapterTwoButton = composeRule.onNodeWithTag("manga-chapter-open-第2话")
            chapterTwoButton.assertIsEnabled()
            chapterTwoButton.performClick()
            assertTrue(
                "Opening chapter two must reach the fixture server before the injected resume-write failure",
                server.chapterTwoRequestStarted.await(15, TimeUnit.SECONDS),
            )
            Log.i("MangaAcceptance", "MANGA_STARTUP_RETRY_MANUAL_CHAPTER_REQUEST_STARTED")
            // Hold both the initial and retried chapter-one responses until we verify
            // the failed manual write. Otherwise a successful fast restore replaces the
            // browse UI before the injected error can be inspected.
            mainList.performScrollToNode(hasTestTag("manga-status-message"))
            composeRule.waitUntil(10_000) {
                textForTag("manga-status-message").contains("injected manual chapter open failure")
            }
            Log.i("MangaAcceptance", "MANGA_STARTUP_RETRY_MANUAL_FAILURE_VISIBLE")
            composeRule.waitUntil(30_000) { server.retryRequestStarted.count == 0L }
            Log.i("MangaAcceptance", "MANGA_STARTUP_RETRY_SECOND_REQUEST_STARTED")
            val pendingAfterFailure = runBlocking { database.mangaReaderResumeDao().get() }
            assertTrue(pendingAfterFailure?.active == true)
            assertEquals(chapterOneUrl, pendingAfterFailure?.chapterUrl)
            assertEquals(1, pendingAfterFailure?.page)

            // The new request proves the manual operation cleared mangaBusy and restarted
            // restoration. Release the fixture responses and verify the real reader.
            server.releaseBlockedRequest.countDown()
            waitForReaderPage(2, 3, 30_000)
            // The reader replaces the browse UI, so its visible page and durable resume row
            // are the authoritative assertions rather than the hidden browse status label.
            val restored = runBlocking { database.mangaReaderResumeDao().get() }
            assertTrue(restored?.active == true)
            assertEquals(chapterOneUrl, restored?.chapterUrl)
            assertEquals(1, restored?.page)
            Log.i("MangaAcceptance", "MANGA_STARTUP_RESTORE_RETRY_AFTER_MANUAL_OPEN_FAILURE_PASS page=2")
        } finally {
            server.releaseBlockedRequest.countDown()
            runCatching { composeRule.waitForIdle() }
            runCatching {
                database.openHelper.writableDatabase.execSQL("DROP TRIGGER IF EXISTS $triggerName")
            }
            runCatching { composeRule.onNodeWithText("返回").performClick() }
            runBlocking {
                sourceId?.let { id ->
                    database.libraryDao().getAllOnce()
                        .filter { it.sourceId == id }
                        .forEach { database.libraryDao().delete(it.id) }
                    database.sourceDao().deleteById(id)
                }
                database.mangaReaderResumeDao().delete()
            }
            server.close()
        }
    }

    private fun textForTag(tag: String): String {
        val nodes = composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes()
        if (nodes.isEmpty()) return ""
        return nodes.joinToString(" ") { node ->
            node.config[androidx.compose.ui.semantics.SemanticsProperties.Text]
                .joinToString(" ") { it.text }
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

    private class RestoreRetryFixtureServer(
        private val images: List<ByteArray>,
        private val blockedPath: String,
    ) : Closeable {
        private val server = ServerSocket(0, 16, InetAddress.getByName("localhost"))
        private val acceptor = Executors.newSingleThreadExecutor { task ->
            Thread(task, "manga-restore-retry-accept").apply { isDaemon = true }
        }
        private val workers = Executors.newCachedThreadPool { task ->
            Thread(task, "manga-restore-retry-client").apply { isDaemon = true }
        }
        private val blockedRequests = AtomicInteger()
        val blockedRequestStarted = CountDownLatch(1)
        val retryRequestStarted = CountDownLatch(1)
        val chapterTwoRequestStarted = CountDownLatch(1)
        val releaseBlockedRequest = CountDownLatch(1)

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
            try {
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
                if (path == blockedPath) {
                    val attempt = blockedRequests.incrementAndGet()
                    Log.i("MangaAcceptance", "MANGA_STARTUP_RETRY_FIXTURE_REQUEST attempt=$attempt")
                    if (attempt == 1) {
                        blockedRequestStarted.countDown()
                    } else {
                        retryRequestStarted.countDown()
                    }
                    check(releaseBlockedRequest.await(60, TimeUnit.SECONDS)) {
                        "The test did not release the chapter-one fixture response"
                    }
                }
                if (path.startsWith("/chapter/2")) {
                    chapterTwoRequestStarted.countDown()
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
                              <a class="chapter" href="/chapter/2">第2话</a>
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
            } catch (_: SocketException) {
                // A cancelled client may close the socket while the fixture holds a response.
                // Treat the resulting broken pipe as expected cancellation, not a test-process crash.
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
