package io.github.hgwdwi.tsubakireader.next.backup

import io.github.hgwdwi.tsubakireader.next.data.LibraryWork
import io.github.hgwdwi.tsubakireader.next.data.MangaChapterProgress
import io.github.hgwdwi.tsubakireader.next.reader.MangaReadingMode
import io.github.hgwdwi.tsubakireader.next.source.LegadoSourcePackImporter
import io.github.hgwdwi.tsubakireader.next.source.MangaSourcePackImporter
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream

class ReaderBackupManagerTest {
    private val novel = LegadoSourcePackImporter.parse(
        """[{"bookSourceName":"Novel","bookSourceType":0,"bookSourceUrl":"https://example.org/","searchUrl":"/search?q={{key}}","ruleSearch":{"bookList":"div.book","name":"a@text","bookUrl":"a@href"},"ruleToc":{"chapterList":"a.chapter","chapterName":"a@text","chapterUrl":"a@href"},"ruleContent":{"content":"#content@html"}}]""".encodeToByteArray()
    ).first.single().copy(enabled = true, verificationState = "CONTENT_PASSED")
    private val pending = LegadoSourcePackImporter.parse(
        """[{"bookSourceName":"Pending","bookSourceType":2,"bookSourceUrl":"https://example.org/"}]""".encodeToByteArray()
    ).first.single()
    private val manga = MangaSourcePackImporter.parse(
        """[{"schema":"tsubaki-manga-source","schemaVersion":"1","name":"Manga","baseUrl":"https://example.org/","search":{"url":"/search?q={{keyword}}","itemSelector":"a.result","title":"@text","detailUrl":"@href"},"detail":{"title":"h1@text"},"chapters":{"itemSelector":"a.chapter","title":"@text","url":"@href"},"pages":{"itemSelector":"img.page","imageUrl":"@src"}}]""".encodeToByteArray()
    ).first.single().copy(enabled = true, verificationState = "MANGA_ACCEPTANCE_PASSED",
        mangaAcceptanceJson = "old-trust")

    @Test fun roundTripPreservesLibraryButInvalidatesSourceTrust() {
        val work = LibraryWork.create("MANGA", manga.id, "Manga", "https://example.org/book", "Book", null)
            .copy(favorite = true, category = "日漫", lastChapterUrl = "https://example.org/ch1",
                lastChapterTitle = "Chapter 1", page = 3, pageCount = 12, lastReadAt = 100,
                author = "作者", artist = "画师", genresText = "动作、奇幻",
                description = "作品简介", publicationStatus = "连载中",
                alternativeTitlesText = "别名一、别名二")
        val chapterProgress = listOf(
            MangaChapterProgress(
                workId = work.id,
                chapterUrl = "https://example.org/chapter/1",
                chapterTitle = "第一话",
                page = 8,
                pageCount = 24,
                lastReadAt = 200L,
                completed = false
            ),
            MangaChapterProgress(
                workId = work.id,
                chapterUrl = "https://example.org/chapter/2",
                chapterTitle = "第二话",
                page = 19,
                pageCount = 20,
                lastReadAt = 300L,
                completed = true
            )
        )
        val bytes = ReaderBackupManager.encode(
            listOf(novel, pending, manga), listOf(work), MangaReadingMode.RTL, chapterProgress
        )
        val payload = ReaderBackupManager.decode(ByteArrayInputStream(bytes))
        val merged = ReaderBackupManager.mergeData(payload)
        assertEquals(3, merged.sources.size)
        assertTrue(merged.sources.all { !it.enabled && it.mangaAcceptanceJson.isBlank() })
        assertTrue(merged.sources.all { it.verificationState == "IMPORTED_UNVERIFIED" })
        assertEquals(work, merged.library.single())
        assertEquals(chapterProgress, merged.mangaChapterProgress)
        assertEquals("作者", merged.library.single().author)
        assertEquals("动作、奇幻", merged.library.single().genresText)
        assertEquals("连载中", merged.library.single().publicationStatus)
        assertEquals(MangaReadingMode.RTL, merged.mangaReadingMode)
        assertTrue(merged.sources.any { it.id == manga.id })
        assertTrue(merged.sources.any { it.classification == "PENDING_REVIEW" })
    }


    @Test fun backupKeepsMihonShelfAndProgressWithoutExportingExecutableExtension() {
        val extensionSource = manga.copy(
            id = "mihon:eu.kanade.tachiyomi.extension.zh.baozimhorg:106040:4242",
            sourceKey = "mihon-goda-fixture",
            name = "GoDa漫画",
            sourceUrl = "https://baozimh.org",
            declaredType = 1,
            classification = "MANGA_MIHO_APK",
            ruleCompatibility = "MIHON_EXTENSION_API",
            verificationState = "MANGA_ACCEPTANCE_PASSED",
            mangaAcceptanceJson = """{"passed":true}""",
            enabled = true
        )
        val work = LibraryWork.create(
            "MANGA", extensionSource.id, extensionSource.name,
            "https://baozimh.org/comic/brain-student-council", "脑洞学生会", null
        ).copy(lastChapterUrl = "https://baozimh.org/chapter/179", lastChapterTitle = "第179话",
            page = 2, pageCount = 18, lastReadAt = 17900L)
        val progress = MangaChapterProgress(
            workId = work.id,
            chapterUrl = "https://baozimh.org/chapter/179",
            chapterTitle = "第179话",
            page = 2,
            pageCount = 18,
            lastReadAt = 17900L,
            completed = false
        )

        val bytes = ReaderBackupManager.encode(
            listOf(extensionSource), listOf(work), MangaReadingMode.VERTICAL, listOf(progress)
        )
        val payload = ReaderBackupManager.decode(ByteArrayInputStream(bytes))
        val restored = ReaderBackupManager.mergeData(payload)

        // Executable Mihon APKs and their acceptance state are not embedded in portable backups.
        assertTrue(payload.novelSources.isEmpty())
        assertTrue(payload.pendingSources.isEmpty())
        assertTrue(payload.mangaSources.isEmpty())
        assertTrue(restored.sources.isEmpty())

        // User-owned shelf and reading history remain portable even if the extension is absent.
        assertEquals(work, restored.library.single())
        assertEquals(progress, restored.mangaChapterProgress.single())
        assertEquals("mihon:eu.kanade.tachiyomi.extension.zh.baozimhorg:106040:4242",
            restored.library.single().sourceId)
    }


    @Test fun legacyBackupPayloadOmitsDefaultMangaMetadataFields() {
        val work = LibraryWork.create(
            "MANGA", manga.id, "Manga", "https://example.org/legacy-book", "Legacy book", null
        )
        val bytes = ReaderBackupManager.encode(listOf(manga), listOf(work), MangaReadingMode.VERTICAL)
        val encoded = bytes.decodeToString()
        assertFalse(encoded.contains("\"author\""))
        assertFalse(encoded.contains("\"genresText\""))
        assertFalse(encoded.contains("\"mangaChapterProgress\""))
        val restored = ReaderBackupManager.decode(ByteArrayInputStream(bytes))
        assertEquals(work, restored.library.single())
    }

    @Test fun checksumRejectsModifiedBackup() {
        val bytes = ReaderBackupManager.encode(listOf(novel), emptyList(), MangaReadingMode.VERTICAL)
        val corrupted = bytes.decodeToString().replace("Novel", "Other").encodeToByteArray()
        assertTrue(runCatching { ReaderBackupManager.decode(ByteArrayInputStream(corrupted)) }.isFailure)
    }

    @Test fun rejectsInvalidLibraryIdentity() {
        val invalid = LibraryWork("wrong", "MANGA", "source", "source", "https://example.org/book",
            "Book", null)
        assertTrue(runCatching {
            ReaderBackupManager.encode(emptyList(), listOf(invalid), MangaReadingMode.VERTICAL)
        }.isFailure)
    }
}
