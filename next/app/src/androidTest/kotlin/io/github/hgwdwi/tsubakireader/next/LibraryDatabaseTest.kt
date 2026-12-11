package io.github.hgwdwi.tsubakireader.next

import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hgwdwi.tsubakireader.next.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LibraryDatabaseTest {
    @Test fun migration4To5AddsNullableAndDefaultedMangaMetadataColumns() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(ctx)
                .name(null)
                .callback(object : SupportSQLiteOpenHelper.Callback(4) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            "CREATE TABLE library_works (" +
                                "id TEXT NOT NULL PRIMARY KEY, family TEXT NOT NULL, sourceId TEXT NOT NULL, " +
                                "sourceName TEXT NOT NULL, detailUrl TEXT NOT NULL, title TEXT NOT NULL, coverUrl TEXT, " +
                                "favorite INTEGER NOT NULL, category TEXT NOT NULL, lastChapterUrl TEXT NOT NULL, " +
                                "lastChapterTitle TEXT NOT NULL, page INTEGER NOT NULL, pageCount INTEGER NOT NULL, " +
                                "chapterCount INTEGER NOT NULL, lastReadAt INTEGER NOT NULL, lastCheckedAt INTEGER NOT NULL, " +
                                "hasUpdate INTEGER NOT NULL, chapterFingerprint TEXT NOT NULL, addedAt INTEGER NOT NULL)"
                        )
                        db.execSQL("CREATE INDEX IF NOT EXISTS index_library_works_sourceId ON library_works(sourceId)")
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        try {
            val db = helper.writableDatabase
            ReaderDatabase.MIGRATION_4_5.migrate(db)
            val defaults = mutableMapOf<String, String?>()
            db.query("PRAGMA table_info(library_works)").use { cursor ->
                while (cursor.moveToNext()) {
                    defaults[cursor.getString(1)] =
                        if (cursor.isNull(4)) null else cursor.getString(4)
                }
            }
            assertTrue(defaults.keys.containsAll(listOf(
                "author", "artist", "genresText", "description",
                "publicationStatus", "alternativeTitlesText"
            )))
            assertNull(defaults["author"])
            assertNull(defaults["artist"])
            assertEquals("''", defaults["genresText"])
            assertNull(defaults["description"])
            assertNull(defaults["publicationStatus"])
            assertEquals("''", defaults["alternativeTitlesText"])
        } finally {
            helper.close()
        }
    }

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
            "https://progress-test.invalid/book", "Progress persistence fixture", null,
            author = "持久化作者", artist = "持久化画师",
            genres = listOf("动作", "悬疑"), description = "持久化简介",
            publicationStatus = "连载中", alternativeTitles = listOf("持久化别名")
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
            assertEquals("持久化作者", restored.author)
            assertEquals("持久化画师", restored.artist)
            assertEquals("动作、悬疑", restored.genresText)
            assertEquals("持久化简介", restored.description)
            assertEquals("连载中", restored.publicationStatus)
            assertEquals("持久化别名", restored.alternativeTitlesText)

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
