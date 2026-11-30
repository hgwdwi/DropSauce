package org.koitharu.kotatsu.local.data.input

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koitharu.kotatsu.local.data.LocalShelf
import org.koitharu.kotatsu.local.data.LocalShelfClassifier
import org.koitharu.kotatsu.parsers.model.MangaChapter
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** Real local parser + Android URI/bitmap APIs, with private synthetic fixtures. */
@RunWith(AndroidJUnit4::class)
class LocalComicParserIntegrationTest {

    @Test
    fun flatCbzCoverAndNaturalPageOrder() = withFixture { root ->
        val archive = File(root, "Flat.cbz")
        writeArchive(archive, listOf("10.png", "2.png", "1.png"))
        val parser = checkNotNull(LocalMangaParser.getOrNull(archive))
        val summary = parser.getManga(withDetails = false).manga
        val details = parser.getManga(withDetails = true).manga
        assertEquals(summary.id, details.id)
        assertNull(summary.chapters)
        assertEquals(LocalShelf.COMICS, LocalShelfClassifier.classify(archive))
        val cover = Uri.parse(checkNotNull(details.coverUrl))
        assertEquals("1.png", cover.fragment)
        val chapter = checkNotNull(details.chapters).single()
        assertEquals(listOf("1.png", "2.png", "10.png"), pageNames(chapter))
        // The actual archive entry referenced by the parser contains a decodable image.
        ZipFile(archive).use { zip ->
            val entry = checkNotNull(zip.getEntry(checkNotNull(cover.fragment)))
            val image = zip.getInputStream(entry).use { BitmapFactory.decodeStream(it) }
            assertNotNull(image)
            checkNotNull(image).recycle()
        }
    }

    @Test
    fun zipChaptersAreNaturallySortedAndIsolated() = withFixture { root ->
        val archive = File(root, "Chapters.zip")
        writeArchive(archive, listOf(
            "Chapter 10/1.png", "Chapter 2/10.png",
            "Chapter 2/2.png", "Chapter 2/1.png"
        ))
        val details = LocalMangaParser(archive).getManga(withDetails = true).manga
        val chapters = checkNotNull(details.chapters)
        assertEquals(listOf("Chapter 2", "Chapter 10"), chapters.map { Uri.parse(it.url).fragment })
        assertEquals(listOf("1.png", "2.png", "10.png"), pageNames(chapters[0]))
        assertEquals(listOf("1.png"), pageNames(chapters[1]))
    }

    @Test
    fun imageDirectoryReturnsOnlyImagePages() = withFixture { root ->
        val dir = File(root, "Images").apply { check(mkdir()) }
        val png = pngBytes()
        listOf("10.png", "2.png", "1.png").forEach { File(dir, it).writeBytes(png) }
        File(dir, "README.txt").writeText("Not a page")
        val parser = checkNotNull(LocalMangaParser.getOrNull(dir))
        val details = parser.getManga(withDetails = true).manga
        assertEquals(LocalShelf.COMICS, LocalShelfClassifier.classify(dir))
        assertEquals("1.png", Uri.parse(checkNotNull(details.coverUrl)).lastPathSegment)
        assertEquals(listOf("1.png", "2.png", "10.png"), pageNames(checkNotNull(details.chapters).single()))
    }

    @Test
    fun reopeningSameArchiveKeepsChapterAndPageIds() = withFixture { root ->
        val archive = File(root, "Stable.cbz")
        writeArchive(archive, listOf("2.png", "1.png"))
        val first = LocalMangaParser(archive).getManga(withDetails = true).manga
        val second = LocalMangaParser(archive).getManga(withDetails = true).manga
        val a = checkNotNull(first.chapters).single()
        val b = checkNotNull(second.chapters).single()
        assertEquals(first.id, second.id)
        assertEquals(a.id, b.id)
        assertEquals(
            LocalMangaParser(Uri.parse(a.url)).getPages(a).map { it.id },
            LocalMangaParser(Uri.parse(b.url)).getPages(b).map { it.id }
        )
    }

    @Test
    fun invalidArchiveFailsAndUnsupportedTextIsNotAComic() = withFixture { root ->
        val broken = File(root, "Broken.cbz").apply {
            writeBytes(byteArrayOf(0x50, 0x4b, 0x03, 0x04))
        }
        val parser = LocalMangaParser.getOrNull(broken)
        if (parser != null) {
            assertTrue("Truncated archive must fail", runCatching {
                parser.getManga(withDetails = true)
            }.isFailure)
        }
        val text = File(root, "Unsupported.txt").apply { writeText("Plain text") }
        assertNull(LocalMangaParser.getOrNull(text))
    }

    private suspend fun pageNames(chapter: MangaChapter): List<String> =
        LocalMangaParser(Uri.parse(chapter.url)).getPages(chapter).map { page ->
            val uri = Uri.parse(page.url)
            uri.fragment?.substringAfterLast('/') ?: checkNotNull(uri.lastPathSegment)
        }

    private fun writeArchive(file: File, names: List<String>) {
        val png = pngBytes()
        ZipOutputStream(file.outputStream()).use { zip ->
            names.forEach { name ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(png)
                zip.closeEntry()
            }
            zip.putNextEntry(ZipEntry("README.txt"))
            zip.write("Not an image".toByteArray())
            zip.closeEntry()
        }
    }

    private fun pngBytes(): ByteArray {
        val bitmap = Bitmap.createBitmap(16, 24, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(0xff336699.toInt())
            return ByteArrayOutputStream().use { output ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
                output.toByteArray()
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun withFixture(block: suspend (File) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "comic-qa-" + UUID.randomUUID())
        check(root.mkdir())
        try {
            runBlocking { block(root) }
        } finally {
            check(root.deleteRecursively())
        }
    }
}
