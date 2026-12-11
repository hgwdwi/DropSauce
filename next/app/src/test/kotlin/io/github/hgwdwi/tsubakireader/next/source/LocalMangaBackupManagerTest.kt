package io.github.hgwdwi.tsubakireader.next.source

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalMangaBackupManagerTest {
    @Test
    fun cbzPayloadRoundTripsAndRepeatedRestoreIsIdempotent() {
        val root = Files.createTempDirectory("local-manga-backup-cbz-").toFile()
        try {
            val sourceRepository = LocalMangaImportRepository(File(root, "source"))
            val archive = File(root, "sample.cbz")
            ZipOutputStream(FileOutputStream(archive)).use { zip ->
                add(zip, "chapter/001.png", "page-one")
                add(zip, "chapter/002.png", "page-two")
            }
            val original = sourceRepository.importArchiveFile(archive, "本地漫画备份测试.cbz")

            val bytes = ByteArrayOutputStream()
            val exported = LocalMangaBackupManager.export(sourceRepository, bytes)
            assertEquals(1, exported.books)
            assertEquals(2, exported.pages)
            assertEquals(2, exported.files)

            val restoredRepository = LocalMangaImportRepository(File(root, "restored"))
            val firstRestore = LocalMangaBackupManager.restore(
                restoredRepository,
                ByteArrayInputStream(bytes.toByteArray())
            )
            assertEquals(1, firstRestore.booksImported)
            assertEquals(0, firstRestore.booksSkipped)
            assertEquals(2, firstRestore.pagesImported)
            assertEquals(2, firstRestore.filesVerified)

            val restored = restoredRepository.list().single()
            assertEquals(original.id, restored.id)
            assertEquals(original.manifest.sha256, restored.manifest.sha256)
            assertEquals("page-one", restoredRepository.fetchPage(restored, 0).decodeToString())
            assertEquals("page-two", restoredRepository.fetchPage(restored, 1).decodeToString())

            val repeated = LocalMangaBackupManager.restore(
                restoredRepository,
                ByteArrayInputStream(bytes.toByteArray())
            )
            assertEquals(0, repeated.booksImported)
            assertEquals(1, repeated.booksSkipped)
            assertEquals(1, restoredRepository.list().size)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun imageFolderPayloadRoundTrips() {
        val root = Files.createTempDirectory("local-manga-backup-folder-").toFile()
        try {
            val sourceRepository = LocalMangaImportRepository(File(root, "source"))
            val bytes = "image-folder-page".encodeToByteArray()
            val relativeName = "chapter/001.png"
            val digest = MessageDigest.getInstance("SHA-256").apply {
                update(relativeName.encodeToByteArray())
                update(bytes)
            }.digest().toHex()
            val manifest = LocalMangaManifest(
                id = digest.take(24),
                title = "图片目录测试",
                kind = "IMAGE_FOLDER",
                originalName = "fixture-folder",
                sha256 = digest,
                sizeBytes = bytes.size.toLong(),
                pageEntries = listOf("pages/page-0000.png"),
                importedAtEpochMs = 1_700_000_000_000L
            )
            val restoreRoot = sourceRepository.createBackupRestoreStagingRoot()
            val stagedBook = File(restoreRoot, manifest.id)
            val page = File(stagedBook, manifest.pageEntries.single())
            check(page.parentFile?.mkdirs() == true)
            page.writeBytes(bytes)
            sourceRepository.commitRestoredBook(stagedBook, manifest)
            restoreRoot.deleteRecursively()

            val output = ByteArrayOutputStream()
            LocalMangaBackupManager.export(sourceRepository, output)
            val targetRepository = LocalMangaImportRepository(File(root, "target"))
            val report = LocalMangaBackupManager.restore(
                targetRepository,
                ByteArrayInputStream(output.toByteArray())
            )
            assertEquals(1, report.booksImported)
            assertEquals("image-folder-page", targetRepository.fetchPage(targetRepository.list().single(), 0).decodeToString())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun tamperedPayloadIsRejectedWithoutPartialRestore() {
        val root = Files.createTempDirectory("local-manga-backup-tamper-").toFile()
        try {
            val sourceRepository = LocalMangaImportRepository(File(root, "source"))
            val archive = File(root, "tamper.cbz")
            ZipOutputStream(FileOutputStream(archive)).use { zip ->
                add(zip, "001.jpg", "original-page")
            }
            sourceRepository.importArchiveFile(archive)
            val output = ByteArrayOutputStream()
            LocalMangaBackupManager.export(sourceRepository, output)

            val tampered = rewriteZip(output.toByteArray()) { name, content ->
                if (name.startsWith("books/")) "changed-page".encodeToByteArray() else content
            }
            val targetStorage = File(root, "target")
            val targetRepository = LocalMangaImportRepository(targetStorage)
            assertTrue(runCatching {
                LocalMangaBackupManager.restore(targetRepository, ByteArrayInputStream(tampered))
            }.isFailure)
            assertTrue(targetRepository.list().isEmpty())
            assertNoRestoreStaging(targetStorage)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectsUnexpectedTraversalEntryAndMissingCompletionFooter() {
        val root = Files.createTempDirectory("local-manga-backup-invalid-").toFile()
        try {
            val sourceRepository = LocalMangaImportRepository(File(root, "source"))
            val archive = File(root, "safe.cbz")
            ZipOutputStream(FileOutputStream(archive)).use { zip -> add(zip, "001.jpg", "page") }
            sourceRepository.importArchiveFile(archive)
            val output = ByteArrayOutputStream()
            LocalMangaBackupManager.export(sourceRepository, output)
            val valid = output.toByteArray()

            val traversal = rewriteZip(valid, extraEntry = "../escape.jpg")
            val missingFooter = rewriteZip(valid, dropFooter = true)
            val targetStorage = File(root, "target")
            val targetRepository = LocalMangaImportRepository(targetStorage)

            assertTrue(runCatching {
                LocalMangaBackupManager.restore(targetRepository, ByteArrayInputStream(traversal))
            }.isFailure)
            assertTrue(targetRepository.list().isEmpty())
            assertNoRestoreStaging(targetStorage)

            assertTrue(runCatching {
                LocalMangaBackupManager.restore(targetRepository, ByteArrayInputStream(missingFooter))
            }.isFailure)
            assertTrue(targetRepository.list().isEmpty())
            assertNoRestoreStaging(targetStorage)
            assertTrue(!File(root, "escape.jpg").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    private fun add(zip: ZipOutputStream, name: String, value: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(value.encodeToByteArray())
        zip.closeEntry()
    }

    private fun rewriteZip(
        bytes: ByteArray,
        dropFooter: Boolean = false,
        extraEntry: String? = null,
        transform: (String, ByteArray) -> ByteArray = { _, content -> content }
    ): ByteArray {
        val input = ZipInputStream(ByteArrayInputStream(bytes))
        val output = ByteArrayOutputStream()
        val zip = ZipOutputStream(output)
        var addedExtra = false
        while (true) {
            val entry = input.nextEntry ?: break
            val content = input.readBytes()
            input.closeEntry()
            if (dropFooter && entry.name == "backup-complete.json") continue
            zip.putNextEntry(ZipEntry(entry.name))
            zip.write(transform(entry.name, content))
            zip.closeEntry()
            if (extraEntry != null && entry.name == "backup-manifest.json" && !addedExtra) {
                zip.putNextEntry(ZipEntry(extraEntry))
                zip.write("unsafe".encodeToByteArray())
                zip.closeEntry()
                addedExtra = true
            }
        }
        zip.finish()
        zip.close()
        input.close()
        return output.toByteArray()
    }

    private fun assertNoRestoreStaging(storage: File) {
        assertTrue(storage.listFiles().orEmpty().none { it.name.startsWith(".restore-") })
    }

    private fun ByteArray.toHex(): String =
        joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
}
