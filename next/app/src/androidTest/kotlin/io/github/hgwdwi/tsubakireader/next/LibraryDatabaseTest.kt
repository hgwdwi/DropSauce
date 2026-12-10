package io.github.hgwdwi.tsubakireader.next

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hgwdwi.tsubakireader.next.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LibraryDatabaseTest {
    @Test fun favoriteHistoryAndOutOfOrderProgress() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(ctx, ReaderDatabase::class.java).build()
        try {
            val dao = db.libraryDao()
            val work = LibraryWork.create("MANGA", "test", "Fixture", "/book", "Manga", null)
            dao.remember(work)
            dao.favorite(work.id, true)
            dao.categorize(work.id, "Japanese")
            dao.recordRead(work, "/2", "Chapter 2", 4, 10, 200)
            dao.recordRead(work, "/1", "Chapter 1", 1, 10, 100)
            val row = requireNotNull(dao.get(work.id))
            assertTrue(row.favorite)
            assertEquals("Japanese", row.category)
            assertEquals("/2", row.lastChapterUrl)
            assertEquals(4, row.page)
            dao.updateDirectory(work.id, 2, "old", 300)
            assertFalse(requireNotNull(dao.get(work.id)).hasUpdate)
            dao.updateDirectory(work.id, 2, "new", 400)
            assertTrue(requireNotNull(dao.get(work.id)).hasUpdate)
            dao.acknowledgeUpdate(work.id)
            assertFalse(requireNotNull(dao.get(work.id)).hasUpdate)
            val restoredSource = SourceRecordEntity(
                id = "backup-source", sourceKey = "backup-source", name = "Restored",
                sourceUrl = "https://example.org/", declaredType = 0, originalEnabled = true,
                enabled = false, classification = "NOVEL_LEGADO", ruleCompatibility = "BASIC_CSS_GET",
                verificationState = "IMPORTED_UNVERIFIED", rawJson = "{}", sourcePackHash = "hash",
                sourceIndex = 0, importedAtEpochMs = 1, mangaAcceptanceJson = ""
            )
            val restoredWork = LibraryWork.create("NOVEL", "backup-source", "Restored",
                "https://example.org/book", "Restored Book", null)
            val first = db.mergeBackup(listOf(restoredSource), listOf(restoredWork))
            val second = db.mergeBackup(listOf(restoredSource), listOf(restoredWork))
            assertEquals(1, first.sourcesAdded)
            assertEquals(1, first.worksAdded)
            assertEquals(0, second.sourcesAdded)
            assertEquals(0, second.worksAdded)
        } finally { db.close() }
    }

    @Test fun mangaReadingProgressSurvivesDatabaseCloseAndReopen() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val databaseName = "manga-progress-reopen-${System.currentTimeMillis()}.db"
        val work = LibraryWork.create(
            "MANGA", "progress-reopen-fixture", "Fixture",
            "https://progress-test.invalid/book", "Progress persistence fixture", null
        )
        var db: ReaderDatabase? = null
        try {
            db = Room.databaseBuilder(ctx, ReaderDatabase::class.java, databaseName).build()
            db.libraryDao().recordRead(
                work, "https://progress-test.invalid/chapter/7", "第七章",
                page = 12, pages = 28, at = 7000L
            )
            db.close()
            db = null

            // Reopen the same on-disk Room database as a fresh instance.
            db = Room.databaseBuilder(ctx, ReaderDatabase::class.java, databaseName).build()
            val restored = requireNotNull(db.libraryDao().get(work.id))
            assertEquals("https://progress-test.invalid/chapter/7", restored.lastChapterUrl)
            assertEquals("第七章", restored.lastChapterTitle)
            assertEquals(12, restored.page)
            assertEquals(28, restored.pageCount)
            assertEquals(7000L, restored.lastReadAt)

            // A delayed callback from an older screen must not overwrite the newer position.
            db.libraryDao().recordRead(
                work, "https://progress-test.invalid/chapter/2", "第二章",
                page = 1, pages = 9, at = 2000L
            )
            val afterStaleWrite = requireNotNull(db.libraryDao().get(work.id))
            assertEquals("https://progress-test.invalid/chapter/7", afterStaleWrite.lastChapterUrl)
            assertEquals(12, afterStaleWrite.page)
            assertEquals(7000L, afterStaleWrite.lastReadAt)
        } finally {
            db?.close()
            ctx.deleteDatabase(databaseName)
        }
    }

}
