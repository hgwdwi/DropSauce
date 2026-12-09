package io.github.hgwdwi.tsubakireader.next.backup

import io.github.hgwdwi.tsubakireader.next.data.LibraryWork
import io.github.hgwdwi.tsubakireader.next.data.SourceRecordEntity
import io.github.hgwdwi.tsubakireader.next.reader.MangaReadingMode
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream

class ReaderBackupManagerTest {
    private val novel = SourceRecordEntity(
        id = "novel-id", sourceKey = "novel-id", name = "Novel", sourceUrl = "https://example.org/",
        declaredType = 0, originalEnabled = true, enabled = true, classification = "NOVEL_LEGADO",
        ruleCompatibility = "BASIC_CSS_GET", verificationState = "CONTENT_PASSED",
        rawJson = """{"bookSourceName":"Novel","bookSourceType":0,"bookSourceUrl":"https://example.org/","searchUrl":"/search?q={{key}}","ruleSearch":{"bookList":"div.book","name":"a@text","bookUrl":"a@href"},"ruleToc":{"chapterList":"a.chapter","chapterName":"a@text","chapterUrl":"a@href"},"ruleContent":{"content":"#content@html"}}""",
        sourcePackHash = "old", sourceIndex = 0, importedAtEpochMs = 1, mangaAcceptanceJson = "old-trust"
    )
    private val manga = SourceRecordEntity(
        id = "manga-id", sourceKey = "manga-id", name = "Manga", sourceUrl = "https://example.org/",
        declaredType = 1, originalEnabled = true, enabled = true, classification = "MANGA_NATIVE_JSON",
        ruleCompatibility = "NATIVE_MANGA_CSS_V1", verificationState = "MANGA_ACCEPTANCE_PASSED",
        rawJson = """{"schema":"tsubaki-manga-source","schemaVersion":"1","name":"Manga","baseUrl":"https://example.org/","search":{"url":"/search?q={{keyword}}","itemSelector":"a.result","title":"@text","detailUrl":"@href"},"detail":{"title":"h1@text"},"chapters":{"itemSelector":"a.chapter","title":"@text","url":"@href"},"pages":{"itemSelector":"img.page","imageUrl":"@src"}}""",
        sourcePackHash = "old", sourceIndex = 0, importedAtEpochMs = 1, mangaAcceptanceJson = "old-trust"
    )

    @Test fun roundTripPreservesLibraryButInvalidatesSourceTrust() {
        val work = LibraryWork.create("MANGA", "manga-id", "Manga", "https://example.org/book", "Book", null)
            .copy(favorite = true, category = "日漫", lastChapterUrl = "https://example.org/ch1",
                lastChapterTitle = "Chapter 1", page = 3, pageCount = 12, lastReadAt = 100)
        val bytes = ReaderBackupManager.encode(listOf(novel, manga), listOf(work), MangaReadingMode.RTL)
        val payload = ReaderBackupManager.decode(ByteArrayInputStream(bytes))
        val merged = ReaderBackupManager.mergeData(payload)
        assertEquals(2, merged.sources.size)
        assertTrue(merged.sources.all { !it.enabled && it.mangaAcceptanceJson.isBlank() })
        assertTrue(merged.sources.all { it.verificationState == "IMPORTED_UNVERIFIED" })
        assertEquals(work, merged.library.single())
        assertEquals(MangaReadingMode.RTL, merged.mangaReadingMode)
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
