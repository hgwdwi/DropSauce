package org.koitharu.kotatsu.comic.source.cache

import org.koitharu.kotatsu.comic.source.ComicPage
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

class ComicOfflineCbzExporterTest {

    @get:Rule
    val directory = TemporaryFolder()

    private val sourceScope = "private-source-configuration"
    private val firstPage = ComicPage(
        sourceId = "custom-css:cbz-test",
        chapterUrl = "https://source.example/chapter/1",
        url = "https://cdn.example/page/1.jpg",
        index = 0,
    )
    private val secondPage = firstPage.copy(
        url = "https://cdn.example/page/2.png",
        index = 1,
    )
    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 1, 2, 3)
    private val png = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 4, 5, 6,
    )

    private fun store() = ComicOfflineChapterStore(directory.root)

    private class CloseTrackingOutputStream : ByteArrayOutputStream() {
        var wasClosed: Boolean = false
            private set

        override fun close() {
            wasClosed = true
            super.close()
        }
    }

    private fun createCompleteChapter(store: ComicOfflineChapterStore): String {
        val pages = listOf(firstPage, secondPage)
        val chapterId = store.registerChapter(
            pages = pages,
            sourceScope = sourceScope,
            workUrl = "https://source.example/work/private-token",
            workTitle = "Series & <Friends>\u0001😀",
            chapterTitle = "Chapter \"1\"",
            chapterOrdinal = 1,
        )
        store.putPage(firstPage, pages.size, sourceScope, "image/jpeg", jpeg)
        store.putPage(secondPage, pages.size, sourceScope, "image/png", png)
        return chapterId
    }

    @Test
    fun exportsVerifiedOfflineChapterAsOrderedCbzWithComicInfo() {
        val offline = store()
        val chapterId = createCompleteChapter(offline)
        val output = CloseTrackingOutputStream()

        val exportedBytes = offline.exportOfflineChapterAsCbz(chapterId) { output }
        val archiveBytes = output.toByteArray()
        assertTrue(output.wasClosed)
        val entries = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(archiveBytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries[entry.name] = zip.readBytes()
                zip.closeEntry()
            }
        }

        assertEquals((jpeg.size + png.size).toLong(), exportedBytes)
        assertEquals(listOf("0001.jpg", "0002.png", "ComicInfo.xml"), entries.keys.toList())
        assertArrayEquals(jpeg, entries["0001.jpg"])
        assertArrayEquals(png, entries["0002.png"])
        val comicInfo = requireNotNull(entries["ComicInfo.xml"]).toString(Charsets.UTF_8)
        assertTrue(comicInfo.contains("<Series>Series &amp; &lt;Friends&gt;😀</Series>"))
        assertFalse(comicInfo.contains("\u0001"))
        assertTrue(comicInfo.contains("<Title>Chapter &quot;1&quot;</Title>"))
        assertTrue(comicInfo.contains("<Number>1</Number>"))
        assertTrue(comicInfo.contains("<PageCount>2</PageCount>"))
        assertFalse(comicInfo.contains("source.example"))
        assertFalse(comicInfo.contains("private-token"))
    }

    @Test
    fun pagePayloadChangedBetweenValidationAndWriteIsRejected() {
        var reads = 0
        val output = ByteArrayOutputStream()

        val failure = runCatching {
            ComicOfflineCbzExporter.write(
                seriesTitle = "Series",
                chapterTitle = "Chapter",
                chapterOrdinal = 1,
                pageCount = 1,
                pageReader = {
                    reads++
                    ComicOfflineCbzPage(
                        mime = "image/jpeg",
                        bytes = if (reads == 1) jpeg else byteArrayOf(
                            0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 9, 9, 9,
                        ),
                    )
                },
                outputFactory = { output },
            )
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
        assertEquals(2, reads)
    }

    @Test
    fun incompleteOfflineChapterIsRejectedBeforeWritingArchiveBytes() {
        val offline = store()
        val chapterId = offline.registerChapter(
            pages = listOf(firstPage, secondPage),
            sourceScope = sourceScope,
            workUrl = "https://source.example/work/partial",
            workTitle = "Partial Series",
            chapterTitle = "Partial Chapter",
            chapterOrdinal = 2,
        )
        offline.putPage(firstPage, 2, sourceScope, "image/jpeg", jpeg)
        var outputOpened = false

        val failure = runCatching {
            offline.exportOfflineChapterAsCbz(chapterId) {
                outputOpened = true
                ByteArrayOutputStream()
            }
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
        assertFalse(outputOpened)
    }

    @Test
    fun corruptOfflinePagePreventsExportAndIsNotIncludedInArchive() {
        val offline = store()
        val chapterId = createCompleteChapter(offline)
        val pageFile = directory.root.walkTopDown().single {
            it.isFile && it.extension == "png"
        }
        pageFile.writeBytes(jpeg)
        var outputOpened = false

        val failure = runCatching {
            offline.exportOfflineChapterAsCbz(chapterId) {
                outputOpened = true
                ByteArrayOutputStream()
            }
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
        assertFalse(outputOpened)
        assertEquals(1, offline.listChapters().single().downloadedPages)
    }
}
