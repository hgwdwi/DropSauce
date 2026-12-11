package io.github.hgwdwi.tsubakireader.next

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hgwdwi.tsubakireader.next.reader.MangaReaderScreen
import io.github.hgwdwi.tsubakireader.next.reader.MangaReaderSession
import io.github.hgwdwi.tsubakireader.next.reader.MangaReaderStore
import io.github.hgwdwi.tsubakireader.next.reader.MangaReadingMode
import io.github.hgwdwi.tsubakireader.next.source.LocalMangaBookEngine
import io.github.hgwdwi.tsubakireader.next.source.LocalMangaBackupManager
import io.github.hgwdwi.tsubakireader.next.source.LocalMangaImportRepository
import io.github.hgwdwi.tsubakireader.next.source.MangaImageDecoder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.ByteArrayOutputStream
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LocalMangaImportDeviceTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun pdfImportPersistsRendersAndDeletesOnDevice() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "local-manga-device-${UUID.randomUUID()}")
        check(root.mkdirs())
        try {
            val pdf = File(root, "fixture.pdf")
            val document = PdfDocument()
            try {
                val pageInfo = PdfDocument.PageInfo.Builder(320, 480, 1).create()
                val page = document.startPage(pageInfo)
                page.canvas.drawColor(Color.WHITE)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.RED
                    style = Paint.Style.FILL
                }
                page.canvas.drawRect(40f, 60f, 140f, 160f, paint)
                document.finishPage(page)
                FileOutputStream(pdf).use { document.writeTo(it) }
            } finally {
                document.close()
            }

            val libraryRoot = File(root, "library")
            val repository = LocalMangaImportRepository(libraryRoot)
            val book = repository.importArchiveFile(pdf, "device-fixture.pdf")
            assertEquals("PDF", book.kind)
            assertEquals(1, book.pageCount)
            assertEquals(pdf.length(), book.manifest.sizeBytes)

            val renderedBytes = repository.fetchPage(book, 0)
            val rendered = BitmapFactory.decodeByteArray(renderedBytes, 0, renderedBytes.size)
                ?: error("PdfRenderer returned undecodable image bytes")
            try {
                assertEquals(320, rendered.width)
                assertEquals(480, rendered.height)
                assertEquals(Color.RED, rendered.getPixel(80, 80))
            } finally {
                rendered.recycle()
            }

            // A fresh repository instance models process restart and must recover the manifest.
            val reopenedRepository = LocalMangaImportRepository(libraryRoot)
            val restored = reopenedRepository.list().single()
            assertEquals(book.id, restored.id)
            assertEquals(book.manifest.sha256, restored.manifest.sha256)
            assertTrue(reopenedRepository.fetchPage(restored, 0).isNotEmpty())

            reopenedRepository.delete(book.id)
            assertTrue(reopenedRepository.list().isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun pdfPayloadSurvivesSeparateBackupAndRestore() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "local-manga-pdf-backup-${UUID.randomUUID()}")
        check(root.mkdirs())
        try {
            val pdf = File(root, "backup-fixture.pdf")
            val document = PdfDocument()
            try {
                val pageInfo = PdfDocument.PageInfo.Builder(320, 480, 1).create()
                val page = document.startPage(pageInfo)
                page.canvas.drawColor(Color.WHITE)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.BLUE
                    style = Paint.Style.FILL
                }
                page.canvas.drawRect(40f, 60f, 140f, 160f, paint)
                document.finishPage(page)
                FileOutputStream(pdf).use { document.writeTo(it) }
            } finally {
                document.close()
            }

            val sourceRepository = LocalMangaImportRepository(File(root, "source"))
            val original = sourceRepository.importArchiveFile(pdf, "backup-fixture.pdf")
            val backup = ByteArrayOutputStream()
            val exported = LocalMangaBackupManager.export(sourceRepository, backup)
            assertEquals(1, exported.books)
            assertEquals(1, exported.pages)
            assertEquals(1, exported.files)

            val restoredRepository = LocalMangaImportRepository(File(root, "restored"))
            val report = LocalMangaBackupManager.restore(
                restoredRepository,
                ByteArrayInputStream(backup.toByteArray())
            )
            assertEquals(1, report.booksImported)
            val restored = restoredRepository.list().single()
            assertEquals(original.id, restored.id)
            val bytes = restoredRepository.fetchPage(restored, 0)
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                ?: error("Restored PDF page could not be decoded")
            try {
                assertEquals(320, bitmap.width)
                assertEquals(480, bitmap.height)
                assertEquals(Color.BLUE, bitmap.getPixel(80, 80))
            } finally {
                bitmap.recycle()
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun importedArchivePagesRenderThroughTheUnifiedMangaReader() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "local-manga-reader-${UUID.randomUUID()}")
        check(root.mkdirs())
        val store = MangaReaderStore(context)
        try {
            val archive = File(root, "reader-fixture.cbz")
            ZipOutputStream(FileOutputStream(archive)).use { zip ->
                addImage(zip, "chapter/page1.png", png(Color.RED))
                addImage(zip, "chapter/page2.png", png(Color.GREEN))
                addImage(zip, "chapter/page3.png", png(Color.BLUE))
            }

            val repository = LocalMangaImportRepository(File(root, "library"))
            val book = repository.importArchiveFile(archive, "本地阅读测试.cbz")
            assertEquals(
                listOf("pages/page-0000.png", "pages/page-0001.png", "pages/page-0002.png"),
                book.manifest.pageEntries
            )
            val engine = LocalMangaBookEngine(repository, book)
            val source = book.descriptor()
            val session = runBlocking {
                val detail = engine.loadDetail(source, book.detailUrl)
                val chapters = engine.loadChapters(source, detail)
                val pages = engine.loadPages(source, chapters.single())
                MangaReaderSession(
                    source = source,
                    revision = book.manifest.sha256,
                    engine = engine,
                    bookTitle = book.title,
                    bookKey = book.detailUrl,
                    chapters = chapters,
                    chapterIndex = 0,
                    pages = pages
                )
            }
            val progress = CopyOnWriteArrayList<Int>()
            val firstPageBytes = runBlocking { engine.fetchImage(source, session.pages.first()) }
            val firstPageBitmap = MangaImageDecoder.decode(firstPageBytes)
            try {
                assertEquals(Color.RED, firstPageBitmap.getPixel(0, 0))
            } finally {
                firstPageBitmap.recycle()
            }
            runBlocking {
                store.clearCache()
                store.saveMode(MangaReadingMode.VERTICAL)
                // The content-addressed fixture is stable across runs; reset its saved position
                // so this test always verifies the first page rather than stale reader progress.
                store.save(session, 0)
                assertEquals(0, store.restore(session))
            }

            composeRule.setContent {
                MaterialTheme {
                    MangaReaderScreen(
                        initialSession = session,
                        onClose = {},
                        onProgress = { _, page -> progress += page }
                    )
                }
            }
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithContentDescription("第 1 页").fetchSemanticsNodes().isNotEmpty() ||
                    composeRule.onAllNodesWithText("第 1 页加载失败").fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue(
                "Local manga page failed to load in the unified reader",
                composeRule.onAllNodesWithContentDescription("第 1 页").fetchSemanticsNodes().isNotEmpty()
            )
            assertTrue(composeRule.onAllNodesWithText("本地阅读测试").fetchSemanticsNodes().isNotEmpty())

            composeRule.onNodeWithText("横向从左到右").performClick()
            composeRule.onNodeWithText("下一页").performClick()
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithContentDescription("第 2 页")
                    .fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithText("2 / 3").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.waitUntil(5_000) { progress.any { it >= 1 } }
            assertTrue("Local engine did not report page progress", progress.any { it >= 1 })
        } finally {
            composeRule.waitForIdle()
            runBlocking {
                store.saveMode(MangaReadingMode.VERTICAL)
                store.clearCache()
            }
            root.deleteRecursively()
        }
    }

    private fun addImage(zip: ZipOutputStream, name: String, bytes: ByteArray) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(bytes)
        zip.closeEntry()
    }

    private fun png(color: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(160, 220, Bitmap.Config.ARGB_8888)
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
}
