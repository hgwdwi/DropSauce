package io.github.hgwdwi.tsubakireader.next

import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hgwdwi.tsubakireader.next.source.LocalMangaImportRepository
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LocalMangaImportDeviceTest {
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
}
