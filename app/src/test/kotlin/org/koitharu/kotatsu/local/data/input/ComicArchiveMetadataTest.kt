package org.koitharu.kotatsu.local.data.input

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ComicArchiveMetadataTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun extractsComicTitleWritersAndSummary() {
        val xml = """<ComicInfo><Title>漫画一</Title><Series>Series</Series><Writer> A, B, A </Writer><Summary>Short &amp; clear</Summary></ComicInfo>"""
        val result = requireNotNull(ComicArchiveMetadata.parse(xml.toByteArray()))
        assertEquals("漫画一", result.title)
        assertEquals(setOf("A", "B"), result.authors)
        assertEquals("Short & clear", result.summary)
    }

    @Test fun rejectsDeclarationsInvalidRootAndOversizedInput() {
        assertNull(ComicArchiveMetadata.parse("""<!DOCTYPE ComicInfo [<!ENTITY x SYSTEM "file:///private">]><ComicInfo><Title>&x;</Title></ComicInfo>""".toByteArray()))
        assertNull(ComicArchiveMetadata.parse("<other><Title>wrong</Title></other>".toByteArray()))
        assertNull(ComicArchiveMetadata.parse(ByteArray(256 * 1024 + 1)))
    }

    @Test fun readsOnlyRootComicInfoFromArchive() {
        val file = folder.newFile("comic.cbz")
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("ComicInfo.xml"))
            zip.write("<ComicInfo><Series>Series</Series></ComicInfo>".toByteArray())
            zip.closeEntry()
        }
        assertEquals("Series", ComicArchiveMetadata.read(file)?.title)
    }
}
