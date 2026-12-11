package io.github.hgwdwi.tsubakireader.next.source

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalMangaImportRepositoryTest {
    @Test
    fun importsZipWithNaturalPageOrderAndRejectsArchivePaths() {
        val root = Files.createTempDirectory("local-manga-test-").toFile()
        val archive = File(root, "fixture.cbz")
        val storage = File(root, "storage")
        try {
            ZipOutputStream(FileOutputStream(archive)).use { zip ->
                add(zip, "chapter/page10.jpg", "ten")
                add(zip, "chapter/page2.jpg", "two")
                add(zip, "../../escape.jpg", "outside")
                add(zip, "chapter/page1.jpg", "one")
                add(zip, "README.txt", "not an image")
            }

            val repository = LocalMangaImportRepository(storage)
            val book = repository.importArchiveFile(archive)
            assertEquals("CBZ", book.kind)
            assertEquals(4, book.pageCount)
            assertEquals(
                listOf("pages/page-0000.jpg", "pages/page-0001.jpg", "pages/page-0002.jpg", "pages/page-0003.jpg"),
                book.manifest.pageEntries
            )
            assertEquals("outside", repository.fetchPage(book, 0).decodeToString())
            assertEquals("one", repository.fetchPage(book, 1).decodeToString())
            assertEquals("two", repository.fetchPage(book, 2).decodeToString())
            assertEquals("ten", repository.fetchPage(book, 3).decodeToString())
            assertTrue(!File(root, "escape.jpg").exists())

            val repeated = repository.importArchiveFile(archive)
            assertEquals(book.id, repeated.id)
            assertEquals(1, repository.list().size)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun localEngineUsesSameMangaReaderContract() = runBlocking {
        val root = Files.createTempDirectory("local-manga-engine-test-").toFile()
        try {
            val archive = File(root, "single.zip")
            ZipOutputStream(FileOutputStream(archive)).use { zip ->
                add(zip, "1.png", "page-one")
                add(zip, "2.png", "page-two")
            }
            val repository = LocalMangaImportRepository(File(root, "library"))
            val book = repository.importArchiveFile(archive, "本地测试漫画.zip")
            val engine = LocalMangaBookEngine(repository, book)
            val source = book.descriptor()

            val hits = engine.search(source, MangaSearchRequest("测试漫画"))
            assertEquals(1, hits.size)
            assertEquals(book.detailUrl, hits.single().detailUrl)

            val detail = engine.loadDetail(source, hits.single().detailUrl)
            val chapters = engine.loadChapters(source, detail)
            assertEquals(1, chapters.size)

            val pages = engine.loadPages(source, chapters.single())
            assertEquals(2, pages.size)
            assertEquals("page-one", engine.fetchImage(source, pages[0]).decodeToString())
            assertEquals("page-two", engine.fetchImage(source, pages[1]).decodeToString())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectsArchiveWithTooManyEntriesAndCleansStaging() {
        val root = Files.createTempDirectory("local-manga-entry-limit-test-").toFile()
        try {
            val archive = File(root, "many-entries.zip")
            ZipOutputStream(FileOutputStream(archive)).use { zip ->
                repeat(LocalMangaImportRepository.MAX_ARCHIVE_ENTRIES + 1) { index ->
                    zip.putNextEntry(ZipEntry("metadata/$index.txt"))
                    zip.closeEntry()
                }
            }
            val storage = File(root, "library")
            val repository = LocalMangaImportRepository(storage)

            assertTrue(runCatching { repository.importArchiveFile(archive) }.isFailure)
            assertTrue(repository.list().isEmpty())
            assertTrue(storage.listFiles().orEmpty().none {
                it.isDirectory && it.name.startsWith(".import-")
            })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectsCorruptZipAndDoesNotLeavePartialLibraryEntry() {
        val root = Files.createTempDirectory("local-manga-corrupt-test-").toFile()
        try {
            val archive = File(root, "broken.cbz")
            archive.writeBytes("not a zip".encodeToByteArray())
            val storage = File(root, "library")
            val repository = LocalMangaImportRepository(storage)

            assertTrue(runCatching { repository.importArchiveFile(archive) }.isFailure)
            assertTrue(repository.list().isEmpty())
            assertTrue(storage.listFiles().orEmpty().none { it.isDirectory && it.name.startsWith(".import-") })
        } finally {
            root.deleteRecursively()
        }
    }

    private fun add(zip: ZipOutputStream, name: String, text: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(text.encodeToByteArray())
        zip.closeEntry()
    }
}
