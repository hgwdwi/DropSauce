package org.koitharu.kotatsu.comic.source.cache

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.koitharu.kotatsu.comic.source.ComicPage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class ComicOfflineBackupRestoreTest {

    @get:Rule
    val directory = TemporaryFolder()

    private val sourceScope = "private-source-configuration"
    private val firstPage = ComicPage(
        sourceId = "custom-css:backup-test",
        chapterUrl = "https://source.example/chapter/1",
        url = "https://cdn.example/page/1.jpg",
        index = 0,
    )
    private val secondPage = firstPage.copy(
        url = "https://cdn.example/page/2.png",
        index = 1,
    )
    private val jpeg = ComicOfflineTestImages.jpeg(1)
    private val png = ComicOfflineTestImages.png()

    private fun newStore(name: String) =
        ComicOfflineChapterStore(File(directory.root, name))

    private fun createCompleteChapter(store: ComicOfflineChapterStore): String {
        val pages = listOf(firstPage, secondPage)
        val id = store.registerChapter(
            pages = pages,
            sourceScope = sourceScope,
            workUrl = "https://source.example/work/private-token",
            workTitle = "Backup Series",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 1,
        )
        store.putPage(firstPage, 2, sourceScope, "image/jpeg", jpeg)
        store.putPage(secondPage, 2, sourceScope, "image/png", png)
        store.checkpointOfflinePage(id, 1)
        return id
    }

    private fun backup(store: ComicOfflineChapterStore): ByteArray {
        val output = ByteArrayOutputStream()
        val report = store.exportBackup(outputFactory = { output })
        assertEquals(1, report.chapters)
        assertEquals(2, report.pages)
        assertEquals((jpeg.size + png.size).toLong(), report.totalBytes)
        assertEquals(0, report.skippedInvalidChapters)
        assertEquals(0, report.skippedInvalidPages)
        return output.toByteArray()
    }

    private fun readZip(bytes: ByteArray): LinkedHashMap<String, ByteArray> {
        val entries = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries[entry.name] = zip.readBytes()
                zip.closeEntry()
            }
        }
        return entries
    }

    private fun rewritePagePayloadWithMatchingDigest(
        archive: ByteArray,
        chapterId: String,
        extension: String,
        invalid: ByteArray,
    ): ByteArray {
        val entries = readZip(archive)
        val pagePath = entries.keys.single {
            it.startsWith("chapters/$chapterId/") && it.endsWith(".$extension")
        }
        val original = entries.getValue(pagePath)
        require(original.size == invalid.size)
        fun digest(data: ByteArray): String = java.security.MessageDigest.getInstance("SHA-256")
            .digest(data).joinToString("") { "%02x".format(it.toInt() and 255) }
        val oldHash = digest(original)
        val newHash = digest(invalid)
        val rewritten = ByteArrayOutputStream()
        ZipOutputStream(rewritten).use { zip ->
            entries.forEach { (name, payload) ->
                zip.putNextEntry(ZipEntry(name.replace(oldHash, newHash)))
                when {
                    name == pagePath -> zip.write(invalid)
                    name == "chapters/$chapterId/manifest.json" -> zip.write(
                        payload.toString(Charsets.UTF_8).replace(oldHash, newHash).toByteArray(Charsets.UTF_8),
                    )
                    else -> zip.write(payload)
                }
                zip.closeEntry()
            }
        }
        return rewritten.toByteArray()
    }

    @Test
    fun roundTripsLibraryToFreshStoreWithoutSourceConfigurationOrSecrets() {
        val source = newStore("source")
        val id = createCompleteChapter(source)
        val archive = backup(source)
        val entries = readZip(archive)

        assertTrue(entries.containsKey("backup.json"))
        assertTrue(entries.containsKey("chapters/$id/manifest.json"))
        val serializedText = entries.filterKeys { it.endsWith(".json") }
            .values.joinToString("\n") { it.toString(Charsets.UTF_8) }
        assertFalse(serializedText.contains("https://"))
        assertFalse(serializedText.contains(sourceScope))
        assertFalse(serializedText.contains("private-token"))

        // A fresh store has no source engine, credentials or source configuration.
        val restored = newStore("fresh-install")
        val report = restored.restoreBackup(ByteArrayInputStream(archive))

        assertEquals(1, report.importedChapters)
        assertEquals(0, report.skippedExistingChapters)
        assertEquals(2, report.restoredPages)
        assertEquals((jpeg.size + png.size).toLong(), report.restoredBytes)
        val record = restored.listChapters().single()
        assertEquals(id, record.id)
        assertEquals("Backup Series", record.workTitle)
        assertEquals("Chapter 1", record.chapterTitle)
        assertTrue(record.isComplete)
        assertEquals(1, record.lastPageIndex)
        assertArrayEquals(jpeg, restored.readOfflinePage(id, 0)?.bytes)
        assertArrayEquals(png, restored.readOfflinePage(id, 1)?.bytes)
    }

    @Test
    fun staticWebpSurvivesBackupRestoreAndCbzExport() {
        val source = newStore("webp-source")
        val id = source.registerChapter(
            pages = listOf(firstPage),
            sourceScope = sourceScope,
            workUrl = "https://source.example/work/webp",
            workTitle = "WebP Series",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 1,
        )
        // Real 1x1 lossless WebP fixture; actual raster decoding is covered by instrumentation.
        val bytes = ComicOfflineTestImages.webp()
        source.putPage(firstPage, 1, sourceScope, "image/webp", bytes)
        val archive = ByteArrayOutputStream()
        assertEquals(1, source.exportBackup(outputFactory = { archive }).pages)
        assertTrue(readZip(archive.toByteArray()).keys.any { it.endsWith(".webp") })
        val restored = newStore("webp-restored")
        assertEquals(1, restored.restoreBackup(ByteArrayInputStream(archive.toByteArray())).restoredPages)
        val page = requireNotNull(restored.readOfflinePage(id, 0))
        assertEquals("image/webp", page.mime)
        assertArrayEquals(bytes, page.bytes)
        val cbz = ByteArrayOutputStream()
        assertEquals(bytes.size.toLong(), restored.exportOfflineChapterAsCbz(id) { cbz })
        assertArrayEquals(bytes, readZip(cbz.toByteArray())["0001.webp"])
    }

    @Test
    fun restoreRejectsWebpAnimationChunkEvenWithMatchingDigestAndPrefix() {
        val source = newStore("webp-untrusted-source")
        val id = source.registerChapter(
            pages = listOf(firstPage),
            sourceScope = sourceScope,
            workUrl = "https://source.example/work/webp",
            workTitle = "WebP Series",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 1,
        )
        // Seed the archive with a valid static WebP, then tamper the exported payload into
        // an animated RIFF container while keeping the manifest digest internally consistent.
        val bytes = ComicOfflineTestImages.webp()
        source.putPage(firstPage, 1, sourceScope, "image/webp", bytes)
        val original = ByteArrayOutputStream()
        source.exportBackup(outputFactory = { original })
        val entries = readZip(original.toByteArray())
        val pagePath = entries.keys.single { it.endsWith(".webp") }
        val invalid = bytes + "ANIM".toByteArray() + byteArrayOf(0, 0, 0, 0)
        val riffSize = invalid.size - 8
        for (index in 0..3) {
            invalid[4 + index] = (riffSize ushr (index * 8)).toByte()
        }
        fun digest(data: ByteArray): String = java.security.MessageDigest.getInstance("SHA-256")
            .digest(data).joinToString("") { "%02x".format(it.toInt() and 255) }
        val oldHash = digest(bytes)
        val newHash = digest(invalid)
        val rewritten = ByteArrayOutputStream()
        ZipOutputStream(rewritten).use { zip ->
            entries.forEach { (name, payload) ->
                zip.putNextEntry(ZipEntry(name.replace(oldHash, newHash)))
                when (name) {
                    pagePath -> zip.write(invalid)
                    "chapters/$id/manifest.json" -> zip.write(
                        payload.toString(Charsets.UTF_8).replace(oldHash, newHash).toByteArray(Charsets.UTF_8),
                    )
                    else -> zip.write(payload)
                }
                zip.closeEntry()
            }
        }
        val target = newStore("webp-untrusted-target")
        val failure = runCatching {
            target.restoreBackup(ByteArrayInputStream(rewritten.toByteArray()))
        }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
        assertEquals(0, target.chapterCount())
    }

    @Test
    fun restoreRejectsJpegAndPngWithMatchingDigestButInvalidContainer() {
        val source = newStore("raster-untrusted-source")
        val id = createCompleteChapter(source)
        val archive = backup(source)
        val invalidJpeg = jpeg.copyOf().also { it[it.lastIndex] = 0 }
        val invalidPng = png.copyOf().also {
            it[it.lastIndex] = (it.last().toInt() xor 1).toByte()
        }

        listOf(
            "jpg" to invalidJpeg,
            "png" to invalidPng,
        ).forEach { (extension, invalid) ->
            val tampered = rewritePagePayloadWithMatchingDigest(archive, id, extension, invalid)
            val target = newStore("raster-untrusted-target-$extension")
            val failure = runCatching {
                target.restoreBackup(ByteArrayInputStream(tampered))
            }.exceptionOrNull()

            assertTrue("$extension payload must fail full container validation",
                failure is IllegalArgumentException)
            assertEquals(0, target.chapterCount())
        }
    }

    @Test
    fun restoreSkipsDuplicateChapterWithoutOverwritingExistingData() {
        val source = newStore("source")
        createCompleteChapter(source)
        val archive = backup(source)
        val restored = newStore("target")

        assertEquals(1, restored.restoreBackup(ByteArrayInputStream(archive)).importedChapters)
        val second = restored.restoreBackup(ByteArrayInputStream(archive))

        assertEquals(0, second.importedChapters)
        assertEquals(1, second.skippedExistingChapters)
        assertEquals(1, restored.chapterCount())
        assertArrayEquals(jpeg, restored.readOfflinePage(restored.listChapters().single().id, 0)?.bytes)
    }

    @Test
    fun preservesIncompleteChapterAndDownloadedPages() {
        val source = newStore("source")
        source.registerChapter(
            pages = listOf(firstPage, secondPage),
            sourceScope = sourceScope,
            workUrl = "https://source.example/work/partial",
            workTitle = "Partial Series",
            chapterTitle = "Partial Chapter",
            chapterOrdinal = 2,
        )
        source.putPage(firstPage, 2, sourceScope, "image/jpeg", jpeg)
        val output = ByteArrayOutputStream()
        val export = source.exportBackup(outputFactory = { output })
        assertEquals(1, export.chapters)
        assertEquals(1, export.pages)

        val restored = newStore("target")
        val report = restored.restoreBackup(ByteArrayInputStream(output.toByteArray()))
        val record = restored.listChapters().single()

        assertEquals(1, report.importedChapters)
        assertFalse(record.isComplete)
        assertEquals(1, record.downloadedPages)
        assertArrayEquals(jpeg, restored.readOfflinePage(record.id, 0)?.bytes)
        assertTrue(restored.readOfflinePage(record.id, 1) == null)
    }

    @Test
    fun selectedExportIncludesOnlyTheRequestedChapter() {
        val source = newStore("source")
        val selectedId = createCompleteChapter(source)
        val otherFirst = firstPage.copy(
            chapterUrl = "https://source.example/chapter/other",
            url = "https://cdn.example/page/other-1.jpg",
        )
        val otherSecond = secondPage.copy(
            chapterUrl = otherFirst.chapterUrl,
            url = "https://cdn.example/page/other-2.png",
        )
        source.registerChapter(
            pages = listOf(otherFirst, otherSecond),
            sourceScope = sourceScope,
            workUrl = "https://source.example/work/other",
            workTitle = "Other Series",
            chapterTitle = "Chapter 1",
            chapterOrdinal = 1,
        )
        source.putPage(otherFirst, 2, sourceScope, "image/jpeg", jpeg)
        source.putPage(otherSecond, 2, sourceScope, "image/png", png)

        val output = ByteArrayOutputStream()
        val report = source.exportBackup(outputFactory = { output }, chapterIds = setOf(selectedId))

        assertEquals(1, report.chapters)
        assertEquals(2, report.pages)
        val restored = newStore("selected-target")
        assertEquals(1, restored.restoreBackup(ByteArrayInputStream(output.toByteArray())).importedChapters)
        assertEquals(listOf(selectedId), restored.listChapters().map { it.id })
    }

    @Test
    fun exportSkipsCorruptPageAndReportsItInsteadOfPackagingBadData() {
        val sourceRoot = File(directory.root, "source")
        val source = ComicOfflineChapterStore(sourceRoot)
        val id = createCompleteChapter(source)
        val corruptPage = File(sourceRoot, id).listFiles().orEmpty()
            .first { it.name.endsWith(".jpg") }
        corruptPage.writeBytes(byteArrayOf(1, 2, 3, 4))

        val output = ByteArrayOutputStream()
        val report = source.exportBackup(outputFactory = { output })

        assertEquals(1, report.chapters)
        assertEquals(1, report.pages)
        assertEquals(1, report.skippedInvalidPages)
        val restored = newStore("target")
        val restore = restored.restoreBackup(ByteArrayInputStream(output.toByteArray()))
        assertEquals(1, restore.importedChapters)
        assertEquals(1, restored.listChapters().single().downloadedPages)
    }

    @Test
    fun emptyLibraryDoesNotOpenBackupDestination() {
        val empty = newStore("empty")
        var destinationOpened = false

        val failure = runCatching {
            empty.exportBackup(outputFactory = {
                destinationOpened = true
                ByteArrayOutputStream()
            })
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
        assertFalse(destinationOpened)
    }

    @Test
    fun removesInterruptedRestoreStagingOnNextStoreInitialization() {
        val root = File(directory.root, "recover")
        val stale = File(root, ".restore-txn-interrupted")
        assertTrue(stale.mkdirs())
        File(stale, "partial-page.tmp").writeBytes(byteArrayOf(1, 2, 3))

        val recovered = ComicOfflineChapterStore(root)

        assertFalse(stale.exists())
        assertEquals(0, recovered.chapterCount())
    }

    @Test
    fun rejectsPathTraversalBeforeCommittingAnyChapter() {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry("../evil.txt"))
            zip.write("not allowed".toByteArray())
            zip.closeEntry()
        }
        val restored = newStore("target")

        val failure = runCatching {
            restored.restoreBackup(ByteArrayInputStream(output.toByteArray()))
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
        assertEquals(0, restored.chapterCount())
        assertFalse(File(directory.root, "evil.txt").exists())
    }

    @Test
    fun fsyncsStagedChapterBeforeMakingItVisible() {
        val source = newStore("source")
        createCompleteChapter(source)
        val archive = backup(source)
        val syncedChapterIds = HashSet<String>()
        val target = ComicOfflineChapterStore(
            File(directory.root, "durable-target"),
            directoryMover = { from, to ->
                assertTrue("Staged chapter must be synced before commit", from.name in syncedChapterIds)
                Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE)
            },
            directorySyncer = { directory ->
                if (directory.name.startsWith("comic-offline-v1-")) syncedChapterIds += directory.name
            },
        )

        val report = target.restoreBackup(ByteArrayInputStream(archive))

        assertEquals(1, report.importedChapters)
        assertEquals(1, syncedChapterIds.size)
    }

    @Test
    fun rollsBackEarlierChapterCommitsWhenALaterCommitFails() {
        val source = newStore("source")
        createCompleteChapter(source)
        val secondFirst = firstPage.copy(
            chapterUrl = "https://source.example/chapter/2",
            url = "https://cdn.example/page/3.jpg",
        )
        val secondPageCopy = secondPage.copy(
            chapterUrl = secondFirst.chapterUrl,
            url = "https://cdn.example/page/4.png",
        )
        source.registerChapter(
            pages = listOf(secondFirst, secondPageCopy),
            sourceScope = sourceScope,
            workUrl = "https://source.example/work/private-token",
            workTitle = "Backup Series",
            chapterTitle = "Chapter 2",
            chapterOrdinal = 2,
        )
        source.putPage(secondFirst, 2, sourceScope, "image/jpeg", jpeg)
        source.putPage(secondPageCopy, 2, sourceScope, "image/png", png)
        val archiveOutput = ByteArrayOutputStream()
        assertEquals(2, source.exportBackup(outputFactory = { archiveOutput }).chapters)

        var moves = 0
        val target = ComicOfflineChapterStore(
            File(directory.root, "rollback-target"),
            directoryMover = { from, to ->
                moves++
                if (moves == 2) throw IOException("Injected commit failure")
                Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE)
            },
        )
        val failure = runCatching {
            target.restoreBackup(ByteArrayInputStream(archiveOutput.toByteArray()))
        }.exceptionOrNull()

        assertTrue(failure is IOException)
        assertEquals(0, target.chapterCount())
        assertEquals(0L, target.totalBytes())
    }

    @Test
    fun rejectsRestoreThatWouldExceedOfflineStorageQuotaBeforeCommit() {
        val source = newStore("source")
        createCompleteChapter(source)
        val archive = backup(source)
        val constrained = ComicOfflineChapterStore(
            File(directory.root, "constrained"),
            maxTotalBytes = 16,
            maxChapterBytes = 16,
            maxChapters = 1,
        )

        val failure = runCatching {
            constrained.restoreBackup(ByteArrayInputStream(archive))
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
        assertEquals(0, constrained.chapterCount())
        assertEquals(0L, constrained.totalBytes())
    }

    @Test
    fun rejectsUnsupportedBackupVersionBeforeCommit() {
        val source = newStore("source")
        createCompleteChapter(source)
        val entries = readZip(backup(source))
        val rewritten = ByteArrayOutputStream()
        ZipOutputStream(rewritten).use { zip ->
            entries.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                if (name == "backup.json") {
                    zip.write(bytes.toString(Charsets.UTF_8).replace("\"version\":1", "\"version\":99").toByteArray())
                } else {
                    zip.write(bytes)
                }
                zip.closeEntry()
            }
        }
        val restored = newStore("target")

        val failure = runCatching {
            restored.restoreBackup(ByteArrayInputStream(rewritten.toByteArray()))
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
        assertEquals(0, restored.chapterCount())
    }

    @Test
    fun rejectsOversizedCompressedPageEntryBeforeCommit() {
        val source = newStore("source")
        val id = createCompleteChapter(source)
        val original = readZip(backup(source))
        val oversized = ByteArray(16 * 1024 * 1024 + 1)
        val malicious = ByteArrayOutputStream()
        ZipOutputStream(malicious).use { zip ->
            original.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
            zip.putNextEntry(
                ZipEntry("chapters/$id/comicv1-${"a".repeat(64)}-${"b".repeat(64)}.jpg"),
            )
            zip.write(oversized)
            zip.closeEntry()
        }
        val restored = newStore("target")

        val failure = runCatching {
            restored.restoreBackup(ByteArrayInputStream(malicious.toByteArray()))
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
        assertEquals(0, restored.chapterCount())
        assertEquals(0L, restored.totalBytes())
    }

    @Test
    fun rejectsTruncatedBackupWithoutExposingStagedChapter() {
        val source = newStore("source")
        createCompleteChapter(source)
        val archive = backup(source)
        val truncated = archive.copyOf(archive.size / 2)
        val restored = newStore("target")

        val failure = runCatching {
            restored.restoreBackup(ByteArrayInputStream(truncated))
        }.exceptionOrNull()

        assertTrue("Truncated archive must fail closed", failure != null)
        assertEquals(0, restored.chapterCount())
        assertEquals(0L, restored.totalBytes())
    }

    @Test
    fun rejectsBackupWithMissingReferencedPagePayload() {
        val source = newStore("source")
        createCompleteChapter(source)
        val original = readZip(backup(source))
        val incomplete = ByteArrayOutputStream()
        ZipOutputStream(incomplete).use { zip ->
            original.filterKeys { !it.endsWith(".png") }.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        val restored = newStore("target")

        val failure = runCatching {
            restored.restoreBackup(ByteArrayInputStream(incomplete.toByteArray()))
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
        assertEquals(0, restored.chapterCount())
        assertEquals(0L, restored.totalBytes())
    }

    @Test
    fun rejectsCorruptPagePayloadAndLeavesNoVisibleChapter() {
        val source = newStore("source")
        createCompleteChapter(source)
        val original = readZip(backup(source))
        val corrupted = ByteArrayOutputStream()
        ZipOutputStream(corrupted).use { zip ->
            original.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                if (name.endsWith(".jpg")) {
                    zip.write(bytes.copyOf().also { it[it.lastIndex] = (it.last() + 1).toByte() })
                } else {
                    zip.write(bytes)
                }
                zip.closeEntry()
            }
        }
        val restored = newStore("target")

        val failure = runCatching {
            restored.restoreBackup(ByteArrayInputStream(corrupted.toByteArray()))
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
        assertEquals(0, restored.chapterCount())
        assertTrue(restored.totalBytes() == 0L)
    }
}
