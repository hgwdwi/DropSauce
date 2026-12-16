package io.github.hgwdwi.tsubakireader.next

import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hgwdwi.tsubakireader.next.data.*
import io.github.hgwdwi.tsubakireader.next.backup.ReaderBackupManager
import io.github.hgwdwi.tsubakireader.next.reader.MangaReadingMode
import io.github.hgwdwi.tsubakireader.next.source.LegadoSourcePackImporter
import java.util.UUID
import io.github.hgwdwi.tsubakireader.next.reader.MangaReaderProgressWriter
import java.io.Closeable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlin.coroutines.CoroutineContext
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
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

    @Test fun migration5To6CreatesChapterProgressTableAndCascadeDelete() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(ctx)
                .name(null)
                .callback(object : SupportSQLiteOpenHelper.Callback(5) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE library_works (id TEXT NOT NULL PRIMARY KEY)")
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        try {
            val db = helper.writableDatabase
            db.execSQL("PRAGMA foreign_keys = ON")
            ReaderDatabase.MIGRATION_5_6.migrate(db)
            val columns = mutableSetOf<String>()
            db.query("PRAGMA table_info(manga_chapter_progress)").use { cursor ->
                while (cursor.moveToNext()) columns += cursor.getString(1)
            }
            assertEquals(
                setOf("workId", "chapterUrl", "chapterTitle", "page", "pageCount", "lastReadAt", "completed"),
                columns
            )
            db.execSQL("INSERT INTO library_works(id) VALUES ('work-1')")
            db.execSQL(
                "INSERT INTO manga_chapter_progress(workId, chapterUrl, chapterTitle, page, pageCount, lastReadAt, completed) " +
                    "VALUES ('work-1', '/chapter/1', '第一话', 0, 10, 100, 0)"
            )
            db.execSQL("DELETE FROM library_works WHERE id = 'work-1'")
            db.query("SELECT COUNT(*) FROM manga_chapter_progress").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(0, cursor.getInt(0))
            }
        } finally {
            helper.close()
        }
    }

    @Test fun mangaChapterProgressIsIndependentMonotonicAndCascadesOnDelete() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(ctx, ReaderDatabase::class.java).build()
        try {
            val dao = db.libraryDao()
            val work = LibraryWork.create("MANGA", "chapter-progress", "Fixture", "/book", "Manga", null)
            dao.recordMangaRead(work, "/chapter/1", "第一话", page = 0, pages = 3, at = 100L)
            dao.recordMangaRead(work, "/chapter/1", "第一话", page = 2, pages = 3, at = 200L)
            dao.recordMangaRead(work, "/chapter/1", "第一话", page = 0, pages = 3, at = 150L)
            dao.recordMangaRead(work, "/chapter/2", "第二话", page = 1, pages = 5, at = 300L)

            val progress = dao.getAllChapterProgress().associateBy { it.chapterUrl }
            assertEquals(2, progress["/chapter/1"]?.page)
            assertTrue(progress["/chapter/1"]?.completed == true)
            assertEquals(1, progress["/chapter/2"]?.page)
            assertFalse(progress["/chapter/2"]?.completed == true)
            assertEquals(2, progress.size)

            dao.delete(work.id)
            assertTrue(dao.getAllChapterProgress().isEmpty())
        } finally {
            db.close()
        }
    }

    @Test fun manualChapterReadStateCanBeToggledAndStaleCallbacksAreIgnored() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(ctx, ReaderDatabase::class.java).build()
        try {
            val dao = db.libraryDao()
            val work = LibraryWork.create("MANGA", "manual-state", "Fixture", "/book", "Manga", null)
            dao.setMangaChapterReadState(work, "/chapter/1", "第一话", completed = true, at = 100L)
            val markedRead = requireNotNull(dao.getChapterProgress(work.id, "/chapter/1"))
            assertTrue(markedRead.completed)
            assertEquals(0, markedRead.pageCount)

            dao.setMangaChapterReadState(work, "/chapter/1", "第一话", completed = false, at = 200L)
            val markedUnread = requireNotNull(dao.getChapterProgress(work.id, "/chapter/1"))
            assertFalse(markedUnread.completed)
            assertEquals(0, markedUnread.pageCount)

            // A late callback from the previous reader session must not undo the explicit unread action.
            dao.recordMangaRead(work, "/chapter/1", "第一话", page = 2, pages = 5, at = 150L)
            val afterStaleCallback = requireNotNull(dao.getChapterProgress(work.id, "/chapter/1"))
            assertFalse(afterStaleCallback.completed)
            assertEquals(0, afterStaleCallback.pageCount)

            // Opening the chapter again restores an in-progress state; reaching the final page marks it read.
            dao.recordMangaRead(work, "/chapter/1", "第一话", page = 0, pages = 5, at = 300L)
            assertFalse(requireNotNull(dao.getChapterProgress(work.id, "/chapter/1")).completed)
            dao.recordMangaRead(work, "/chapter/1", "第一话", page = 4, pages = 5, at = 400L)
            assertTrue(requireNotNull(dao.getChapterProgress(work.id, "/chapter/1")).completed)

            // Re-reading from an earlier page returns the chapter to in-progress.
            dao.recordMangaRead(work, "/chapter/1", "第一话", page = 1, pages = 5, at = 500L)
            val reopened = requireNotNull(dao.getChapterProgress(work.id, "/chapter/1"))
            assertFalse(reopened.completed)
            assertEquals(1, reopened.page)
        } finally {
            db.close()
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
            db.libraryDao().recordMangaRead(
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
            val restoredChapter = requireNotNull(
                db.libraryDao().getChapterProgress(work.id, "https://progress-test.invalid/chapter/7")
            )
            assertEquals(12, restoredChapter.page)
            assertEquals(28, restoredChapter.pageCount)
            assertFalse(restoredChapter.completed)

            // A delayed callback from an older screen must not overwrite the newer work position.
            db.libraryDao().recordMangaRead(
                work, "https://progress-test.invalid/chapter/2", "第二章",
                page = 1, pages = 9, at = 2000L
            )
            val afterStaleWrite = requireNotNull(db.libraryDao().get(work.id))
            assertEquals("https://progress-test.invalid/chapter/7", afterStaleWrite.lastChapterUrl)
            assertEquals(12, afterStaleWrite.page)
            assertEquals(7000L, afterStaleWrite.lastReadAt)
            assertEquals(
                12,
                requireNotNull(db.libraryDao().getChapterProgress(
                    work.id, "https://progress-test.invalid/chapter/7"
                )).page
            )
        } finally {
            db?.close()
            ctx.deleteDatabase(databaseName)
        }
    }


    @Test fun mihonExtensionRemovalPreservesShelfAndChapterProgressAcrossReinstall() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val databaseName = "mihon-uninstall-preserve-${System.currentTimeMillis()}.db"
        val sourceId = "mihon:eu.kanade.tachiyomi.extension.zh.baozimhorg:106040:4242"
        val chapterUrl = "https://baozimh.org/chapter/179"
        val source = SourceRecordEntity(
            id = sourceId,
            sourceKey = "mihon-goda-preserve-fixture",
            name = "GoDa漫画",
            sourceUrl = "https://baozimh.org",
            declaredType = 1,
            originalEnabled = false,
            enabled = false,
            classification = "MANGA_MIHO_APK",
            ruleCompatibility = "MIHON_EXTENSION_API",
            verificationState = "IMPORTED_UNVERIFIED",
            rawJson = """{"engine":"mihon-apk","packageName":"eu.kanade.tachiyomi.extension.zh.baozimhorg"}""",
            sourcePackHash = "fixture-goda-apk-hash-v1",
            sourceIndex = 0,
            importedAtEpochMs = 100L
        )
        val work = LibraryWork.create(
            family = "MANGA",
            sourceId = sourceId,
            sourceName = "GoDa漫画",
            detailUrl = "https://baozimh.org/comic/brain-student-council",
            title = "脑洞学生会",
            coverUrl = null
        )
        var db: ReaderDatabase? = null
        try {
            db = Room.databaseBuilder(ctx, ReaderDatabase::class.java, databaseName).build()
            db.reconcileMihonSources(listOf(source))
            db.libraryDao().recordMangaRead(
                work, chapterUrl, "第179话", page = 2, pages = 18, at = 17900L
            )

            // Simulate extension uninstall: reconciliation marks its source unavailable,
            // but must not delete user-owned library records or reading history.
            db.reconcileMihonSources(emptyList())
            val unavailable = requireNotNull(db.sourceDao().getAll().single { it.id == sourceId })
            assertEquals("EXTENSION_UNAVAILABLE", unavailable.verificationState)
            assertFalse(unavailable.enabled)
            db.close()
            db = null

            // Reopen the same file-backed database after the extension has disappeared.
            db = Room.databaseBuilder(ctx, ReaderDatabase::class.java, databaseName).build()
            val preservedWork = requireNotNull(db.libraryDao().get(work.id))
            assertEquals("脑洞学生会", preservedWork.title)
            assertEquals(sourceId, preservedWork.sourceId)
            assertEquals(chapterUrl, preservedWork.lastChapterUrl)
            assertEquals("第179话", preservedWork.lastChapterTitle)
            assertEquals(2, preservedWork.page)
            assertEquals(18, preservedWork.pageCount)
            val preservedProgress = requireNotNull(db.libraryDao().getChapterProgress(work.id, chapterUrl))
            assertEquals(2, preservedProgress.page)
            assertEquals(18, preservedProgress.pageCount)
            assertFalse(preservedProgress.completed)

            // Reinstalling the same extension makes the source visible again, but never
            // restores a previous trust/acceptance state automatically.
            db.reconcileMihonSources(listOf(source))
            val reinstalled = requireNotNull(db.sourceDao().getAll().single { it.id == sourceId })
            assertEquals("IMPORTED_UNVERIFIED", reinstalled.verificationState)
            assertFalse(reinstalled.enabled)
            assertTrue(reinstalled.mangaAcceptanceJson.isBlank())
            assertNotNull(db.libraryDao().get(work.id))
            assertNotNull(db.libraryDao().getChapterProgress(work.id, chapterUrl))

            db.close()
            db = null
            db = Room.databaseBuilder(ctx, ReaderDatabase::class.java, databaseName).build()
            assertEquals("脑洞学生会", requireNotNull(db.libraryDao().get(work.id)).title)
            assertEquals(2, requireNotNull(db.libraryDao().getChapterProgress(work.id, chapterUrl)).page)
        } finally {
            db?.close()
            ctx.deleteDatabase(databaseName)
        }
    }

    @Test fun migration6To7CreatesDurableMangaReaderResumeTable() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(ctx)
                .name(null)
                .callback(object : SupportSQLiteOpenHelper.Callback(6) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE migration_fixture (id INTEGER NOT NULL PRIMARY KEY)")
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        try {
            val db = helper.writableDatabase
            ReaderDatabase.MIGRATION_6_7.migrate(db)
            val columns = mutableSetOf<String>()
            db.query("PRAGMA table_info(manga_reader_resume)").use { cursor ->
                while (cursor.moveToNext()) columns += cursor.getString(1)
            }
            assertEquals(
                setOf(
                    "id", "workId", "sourceId", "sourceName", "sourceRevision", "bookKey",
                    "bookTitle", "chapterUrl", "chapterTitle", "chapterOrder", "page",
                    "readingMode", "active", "updatedAtEpochMs"
                ),
                columns
            )
            db.execSQL(
                "INSERT INTO manga_reader_resume(id, workId, sourceId, sourceName, sourceRevision, " +
                    "bookKey, bookTitle, chapterUrl, chapterTitle, chapterOrder, page, readingMode, active, updatedAtEpochMs) " +
                    "VALUES (1, NULL, 'source', 'Fixture', 'rev', '/book', 'Book', '/chapter/1', 'Chapter 1', 1, 2, 'RTL', 1, 100)"
            )
            db.query("SELECT active, page FROM manga_reader_resume WHERE id = 1").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(1, cursor.getInt(0))
                assertEquals(2, cursor.getInt(1))
            }
        } finally {
            helper.close()
        }
    }

    @Test fun mangaReaderResumeIntentSurvivesDatabaseCloseAndReopenAndHonorsExplicitClose() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val databaseName = "manga-reader-resume-${System.currentTimeMillis()}.db"
        val initial = MangaReaderResumeEntity(
            id = 1,
            workId = "work-resume",
            sourceId = "source-resume",
            sourceName = "Fixture",
            sourceRevision = "source-rev-1",
            bookKey = "https://resume.invalid/book",
            bookTitle = "进程恢复测试",
            chapterUrl = "https://resume.invalid/chapter/8",
            chapterTitle = "第八话",
            chapterOrder = 8,
            page = 4,
            readingMode = "RTL",
            active = true,
            updatedAtEpochMs = 1_000L,
        )
        var db: ReaderDatabase? = null
        try {
            db = Room.databaseBuilder(ctx, ReaderDatabase::class.java, databaseName).build()
            db.mangaReaderResumeDao().begin(initial)
            db.close()
            db = null

            // A new Room instance reads the same durable intent, as it would after process death.
            db = Room.databaseBuilder(ctx, ReaderDatabase::class.java, databaseName).build()
            val restored = requireNotNull(db.mangaReaderResumeDao().get())
            assertTrue(restored.active)
            assertEquals("source-resume", restored.sourceId)
            assertEquals("https://resume.invalid/book", restored.bookKey)
            assertEquals("https://resume.invalid/chapter/8", restored.chapterUrl)
            assertEquals(4, restored.page)
            assertEquals("RTL", restored.readingMode)

            // A late callback from before close cannot resurrect the dismissed session.
            db.mangaReaderResumeDao().markInactive(2_000L)
            db.mangaReaderResumeDao().saveIfNewer(initial.copy(page = 1, updatedAtEpochMs = 1_500L))
            val dismissed = requireNotNull(db.mangaReaderResumeDao().get())
            assertFalse(dismissed.active)
            assertEquals(4, dismissed.page)

            // Opening a new session deliberately starts a new active generation.
            db.mangaReaderResumeDao().begin(initial.copy(page = 2, updatedAtEpochMs = 3_000L))
            val reopened = requireNotNull(db.mangaReaderResumeDao().get())
            assertTrue(reopened.active)
            assertEquals(2, reopened.page)

            // A late callback from the previous chapter must not replace the new chapter,
            // even when its wall-clock timestamp is newer than the active resume row.
            val nextChapter = initial.copy(
                chapterUrl = "https://resume.invalid/chapter/9",
                chapterTitle = "第九话",
                chapterOrder = 9,
                page = 0,
                updatedAtEpochMs = 4_000L,
            )
            db.mangaReaderResumeDao().begin(nextChapter)
            db.mangaReaderResumeDao().saveIfNewer(
                initial.copy(page = 7, updatedAtEpochMs = 9_000L)
            )
            val afterStaleCallback = requireNotNull(db.mangaReaderResumeDao().get())
            assertEquals(nextChapter.chapterUrl, afterStaleCallback.chapterUrl)
            assertEquals("The previous chapter cannot overwrite the current chapter page", 0,
                afterStaleCallback.page)

            // Normal progress within the active chapter must still be accepted.
            db.mangaReaderResumeDao().saveIfNewer(
                nextChapter.copy(page = 1, updatedAtEpochMs = 10_000L)
            )
            assertEquals(1, requireNotNull(db.mangaReaderResumeDao().get()).page)
        } finally {
            db?.close()
            ctx.deleteDatabase(databaseName)
        }
    }

    @Test fun mangaProgressWriterSerializesPagesAndRejectsLateChapterAndCloseCallbacks() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val databaseName = "manga-progress-writer-${System.currentTimeMillis()}.db"
        val db = Room.databaseBuilder(ctx, ReaderDatabase::class.java, databaseName).build()
        val writerScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val writer = MangaReaderProgressWriter(
            scope = writerScope,
            database = db,
        )
        val work = LibraryWork.create(
            family = "MANGA",
            sourceId = "source-progress-writer",
            sourceName = "Fixture",
            detailUrl = "https://writer.invalid/book",
            title = "进度队列测试",
            coverUrl = null,
        )
        fun record(chapter: Int, page: Int) = MangaReaderResumeEntity(
            id = 1,
            workId = work.id,
            sourceId = work.sourceId,
            sourceName = work.sourceName,
            sourceRevision = "writer-rev",
            bookKey = work.detailUrl,
            bookTitle = work.title,
            chapterUrl = "https://writer.invalid/chapter/$chapter",
            chapterTitle = "第${chapter}话",
            chapterOrder = chapter,
            page = page,
            readingMode = "LTR",
            active = true,
            updatedAtEpochMs = 1_000L,
        )
        try {
            val firstChapter = record(1, 0)
            var firstEnqueuedToken: MangaReaderProgressWriter.ReaderToken? = null
            val firstReaderToken = writer.beginReader(firstChapter) { token ->
                firstEnqueuedToken = token
            }
            assertTrue(
                "The UI must receive the token before beginReader suspends for its database commit",
                firstReaderToken === firstEnqueuedToken,
            )

            // Same-millisecond callbacks must retain event order and persist the final page.
            val pageOne = writer.enqueueProgress(record(1, 1), firstReaderToken, work, 5)
            val pageTwo = writer.enqueueProgress(record(1, 2), firstReaderToken, work, 5)
            pageOne.await()
            pageTwo.await()
            val committedResume = requireNotNull(db.mangaReaderResumeDao().get())
            val committedChapterProgress = requireNotNull(
                db.libraryDao().getChapterProgress(work.id, firstChapter.chapterUrl)
            )
            assertEquals(2, committedResume.page)
            assertEquals(2, committedChapterProgress.page)
            assertEquals(
                "Resume and shelf chapter progress must share the same commit timestamp",
                committedResume.updatedAtEpochMs,
                committedChapterProgress.lastReadAt,
            )

            // A page queued before the chapter boundary is valid and must be committed first.
            val finalOldChapterPage = writer.enqueueProgress(record(1, 3), firstReaderToken, work, 5)
            val secondChapter = record(2, 0)
            val beginSecondChapter = writer.enqueueBegin(secondChapter, firstReaderToken)
            finalOldChapterPage.await()
            beginSecondChapter.await()
            assertEquals(3, db.libraryDao().getChapterProgress(work.id, firstChapter.chapterUrl)?.page)

            // A delayed callback from the previous chapter, arriving after the switch, is ignored.
            val staleOldChapter = writer.enqueueProgress(record(1, 4), firstReaderToken, work, 5)
            val secondChapterPage = writer.enqueueProgress(record(2, 1), firstReaderToken, work, 5)
            staleOldChapter.await()
            secondChapterPage.await()
            val switched = requireNotNull(db.mangaReaderResumeDao().get())
            assertEquals(secondChapter.chapterUrl, switched.chapterUrl)
            assertEquals(1, switched.page)
            assertEquals(1, db.libraryDao().getChapterProgress(work.id, secondChapter.chapterUrl)?.page)
            assertEquals(3, db.libraryDao().getChapterProgress(work.id, firstChapter.chapterUrl)?.page)

            // The final page queued before close is saved; callbacks arriving after close are ignored.
            val finalPageBeforeClose = writer.enqueueProgress(record(2, 2), firstReaderToken, work, 5)
            val close = writer.enqueueClose(firstReaderToken, 2_000L)
            val lateProgress = writer.enqueueProgress(record(2, 3), firstReaderToken, work, 5)
            finalPageBeforeClose.await()
            close.await()
            lateProgress.await()
            val closed = requireNotNull(db.mangaReaderResumeDao().get())
            assertFalse(closed.active)
            assertEquals(2, closed.page)
            assertEquals(2, db.libraryDao().getChapterProgress(work.id, secondChapter.chapterUrl)?.page)

            // A deliberate reopen after close creates a new active intent.
            val racingClose = writer.enqueueClose(firstReaderToken, 3_000L)
            val rejectedWhileClosed = writer.enqueueProgress(record(1, 4), firstReaderToken, work, 5)
            val (reopenedToken, reopen) = writer.enqueueOpen(record(1, 2))
            val reopenedPage = writer.enqueueProgress(record(1, 3), reopenedToken, work, 5)
            racingClose.await()
            rejectedWhileClosed.await()
            reopen.await()
            reopenedPage.await()
            val reopened = requireNotNull(db.mangaReaderResumeDao().get())
            assertTrue(reopened.active)
            assertEquals(firstChapter.chapterUrl, reopened.chapterUrl)
            assertEquals(3, reopened.page)

            // Reopening the exact same chapter creates a new reader lifetime. Late progress and
            // close callbacks retained by the previous screen must not affect the new reader.
            writer.enqueueClose(reopenedToken, 4_000L).await()
            val (sameTargetToken, beginSameTarget) = writer.enqueueOpen(record(1, 2))
            val staleSameTargetProgress =
                writer.enqueueProgress(record(1, 4), reopenedToken, work, 5)
            val staleSameTargetClose = writer.enqueueClose(reopenedToken, 5_000L)
            val currentSameTargetProgress =
                writer.enqueueProgress(record(1, 3), sameTargetToken, work, 5)
            beginSameTarget.await()
            staleSameTargetProgress.await()
            staleSameTargetClose.await()
            currentSameTargetProgress.await()

            val sameTargetReopened = requireNotNull(db.mangaReaderResumeDao().get())
            assertTrue("A stale close callback must not close the reopened reader", sameTargetReopened.active)
            assertEquals(firstChapter.chapterUrl, sameTargetReopened.chapterUrl)
            assertEquals(3, sameTargetReopened.page)
        } finally {
            writer.close()
            writerScope.cancel()
            db.close()
            ctx.deleteDatabase(databaseName)
        }
    }
    @Test fun mangaResumeAndShelfProgressRollbackTogetherWhenShelfWriteFails() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val databaseName = "manga-progress-atomic-${System.currentTimeMillis()}.db"
        val db = Room.databaseBuilder(ctx, ReaderDatabase::class.java, databaseName).build()
        val writerScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val writer = MangaReaderProgressWriter(
            scope = writerScope,
            database = db,
        )
        val work = LibraryWork.create(
            family = "MANGA",
            sourceId = "source-atomic-progress",
            sourceName = "Fixture",
            detailUrl = "https://atomic.invalid/book",
            title = "事务回滚测试",
            coverUrl = null,
        )
        fun record(page: Int) = MangaReaderResumeEntity(
            id = 1,
            workId = work.id,
            sourceId = work.sourceId,
            sourceName = work.sourceName,
            sourceRevision = "atomic-rev",
            bookKey = work.detailUrl,
            bookTitle = work.title,
            chapterUrl = "https://atomic.invalid/chapter/1",
            chapterTitle = "第一话",
            chapterOrder = 1,
            page = page,
            readingMode = "WEBTOON",
            active = true,
            updatedAtEpochMs = 1_000L,
        )
        try {
            val readerToken = writer.beginReader(record(0))
            val initialResume = requireNotNull(db.mangaReaderResumeDao().get())
            // Fail after LibraryDao.remember() inserts the work, but before chapter progress
            // is committed. The enclosing ReaderDatabase transaction must roll back all rows.
            db.openHelper.writableDatabase.execSQL(
                """
                CREATE TRIGGER fail_manga_chapter_progress
                BEFORE INSERT ON manga_chapter_progress
                BEGIN
                    SELECT RAISE(ABORT, 'injected chapter progress write failure');
                END
                """.trimIndent()
            )
            val failedProgress = writer.enqueueProgress(record(3), readerToken, work, 5)
            val failure = runCatching { failedProgress.await() }.exceptionOrNull()
            assertNotNull("The injected chapter progress write must fail", failure)

            val persistedResume = requireNotNull(db.mangaReaderResumeDao().get())
            assertEquals("The resume row must roll back exactly", initialResume, persistedResume)
            assertNull("The shelf work insert must roll back", db.libraryDao().get(work.id))
            assertNull(
                "No chapter progress may survive the failed transaction",
                db.libraryDao().getChapterProgress(work.id, record(3).chapterUrl)
            )
        } finally {
            writer.close()
            writerScope.cancel()
            db.close()
            ctx.deleteDatabase(databaseName)
        }
    }


    @Test
    fun newerReaderOpenWinsWhenOlderOpenCommitIsDelayed() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(ctx, ReaderDatabase::class.java).build()
        val dispatcher = MangaReaderWriterGateDispatcher()
        val writerScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val writer = MangaReaderProgressWriter(
            scope = writerScope,
            database = db,
            dispatcher = dispatcher,
        )
        var visibleToken: MangaReaderProgressWriter.ReaderToken? = null

        fun record(chapter: Int, page: Int) = MangaReaderResumeEntity(
            id = 1,
            workId = null,
            sourceId = "startup-restore-race",
            sourceName = "Fixture",
            sourceRevision = "race-rev",
            bookKey = "https://restore-race.invalid/book",
            bookTitle = "恢复竞态测试",
            chapterUrl = "https://restore-race.invalid/chapter/${chapter}",
            chapterTitle = "第${chapter}话",
            chapterOrder = chapter,
            page = page,
            readingMode = "LTR",
            active = true,
            updatedAtEpochMs = 1_000L + chapter,
        )

        try {
            // Hold the Room writer before it can commit either open. Both UI token publications
            // must therefore happen while the durable operations are still pending.
            val olderOpen = async(start = CoroutineStart.UNDISPATCHED) {
                writer.beginReader(record(1, 0)) { token -> visibleToken = token }
            }
            val olderToken = requireNotNull(visibleToken)
            assertFalse("The older Room open must still be pending behind the test gate", olderOpen.isCompleted)

            val newerOpen = async(start = CoroutineStart.UNDISPATCHED) {
                writer.beginReader(record(2, 0)) { token -> visibleToken = token }
            }
            val newerToken = requireNotNull(visibleToken)
            assertNotSame("Every open must publish a distinct reader lifetime", olderToken, newerToken)
            assertSame("The newer manual open must own the visible token immediately", newerToken, visibleToken)
            assertFalse("Neither durable open may complete before the gate is released", olderOpen.isCompleted)
            assertFalse("Neither durable open may complete before the gate is released", newerOpen.isCompleted)

            dispatcher.release()

            // The older database completion arrives first, but it must not republish its token.
            assertSame(olderToken, olderOpen.await())
            assertSame(newerToken, newerOpen.await())
            assertSame("A delayed older completion must not replace the newer UI token", newerToken, visibleToken)

            val afterOpens = requireNotNull(db.mangaReaderResumeDao().get())
            assertEquals("The newer chapter must be the final durable resume target", record(2, 0).chapterUrl, afterOpens.chapterUrl)

            // A callback retained by the older reader is rejected after the newer open wins.
            writer.enqueueProgress(record(1, 1), olderToken, null, 3).await()
            assertEquals(record(2, 0).chapterUrl, requireNotNull(db.mangaReaderResumeDao().get()).chapterUrl)

            writer.enqueueProgress(record(2, 1), newerToken, null, 3).await()
            val latest = requireNotNull(db.mangaReaderResumeDao().get())
            assertEquals(record(2, 1).chapterUrl, latest.chapterUrl)
            assertEquals(1, latest.page)
        } finally {
            dispatcher.release()
            writer.close()
            writerScope.cancel()
            db.close()
            dispatcher.close()
        }
    }
}

private class MangaReaderWriterGateDispatcher : CoroutineDispatcher(), Closeable {
    private val gate = CountDownLatch(1)
    private val executor = Executors.newSingleThreadExecutor()

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        executor.execute {
            gate.await()
            block.run()
        }
    }

    fun release() {
        gate.countDown()
    }

    override fun close() {
        release()
        executor.shutdownNow()
    }

    @Test fun portableBackupRestoresCleanDatabaseAndSurvivesReopen() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "portable-backup-${UUID.randomUUID()}.db"
        val old = Room.inMemoryDatabaseBuilder(ctx, ReaderDatabase::class.java).build()
        val novelSource = LegadoSourcePackImporter.parse(
            """[{"bookSourceName":"Migration novel","bookSourceType":0,"bookSourceUrl":"https://migration.invalid/","searchUrl":"/search?q={{key}}","ruleSearch":{"bookList":"div.book","name":"a@text","bookUrl":"a@href"},"ruleToc":{"chapterList":"a.chapter","chapterName":"a@text","chapterUrl":"a@href"},"ruleContent":{"content":"#content@html"}}]""".encodeToByteArray()
        ).first.single().copy(enabled = true, verificationState = "CONTENT_PASSED")
        val novel = LibraryWork.create(
            "NOVEL", novelSource.id, "Migration novel", "https://migration.invalid/novel", "Migration novel title", null
        ).copy(favorite = true, category = "小说收藏", lastChapterUrl = "/novel/8",
            lastChapterTitle = "第八章", page = 3, pageCount = 12, lastReadAt = 800L)
        // An unavailable extension must not prevent the portable restoration of user records.
        val manga = LibraryWork.create(
            "MANGA", "mihon:fixture:106040:4242", "Missing extension",
            "https://migration.invalid/manga", "Migration manga title", null,
            author = "作者", artist = "画师", genres = listOf("悬疑"), alternativeTitles = listOf("别名")
        ).copy(favorite = true, category = "漫画收藏", lastChapterUrl = "/manga/2",
            lastChapterTitle = "第二话", page = 5, pageCount = 20, lastReadAt = 900L)
        val chapters = listOf(
            MangaChapterProgress(manga.id, "/manga/1", "第一话", 9, 10, 700L, true),
            MangaChapterProgress(manga.id, "/manga/2", "第二话", 5, 20, 900L, false)
        )
        var target: ReaderDatabase? = null
        try {
            old.sourceDao().insertIfAbsent(listOf(novelSource))
            old.libraryDao().insertIfAbsent(listOf(novel, manga))
            chapters.forEach { old.libraryDao().putChapterProgress(it) }
            val bytes = ReaderBackupManager.exportFromDatabase(old, MangaReadingMode.RTL)
            target = Room.databaseBuilder(ctx, ReaderDatabase::class.java, name).build()
            val first = ReaderBackupManager.restoreToDatabase(requireNotNull(target), bytes.inputStream())
            assertEquals(1, first.report.sourcesAdded)
            assertEquals(2, first.report.worksAdded)
            assertEquals(2, first.report.chapterProgressMerged)
            assertEquals(0, first.report.workProgressMerged)
            assertEquals(MangaReadingMode.RTL, first.mangaReadingMode)
            target.close()
            target = null

            target = Room.databaseBuilder(ctx, ReaderDatabase::class.java, name).build()
            val restored = requireNotNull(target)
            assertEquals(listOf(novel, manga).associateBy { it.id },
                restored.libraryDao().getAllOnce().associateBy { it.id })
            assertEquals(chapters.associateBy { it.chapterUrl },
                restored.libraryDao().getAllChapterProgress().associateBy { it.chapterUrl })
            val source = restored.sourceDao().getAll().single()
            assertEquals(novelSource.id, source.id)
            assertFalse(source.enabled)
            assertEquals("IMPORTED_UNVERIFIED", source.verificationState)
            assertTrue(source.mangaAcceptanceJson.isBlank())
            assertFalse(restored.sourceDao().getAll().any { it.id == manga.sourceId })

            val repeat = ReaderBackupManager.restoreToDatabase(restored, bytes.inputStream())
            assertEquals(BackupMergeReport(0, 0, 0, 0), repeat.report)
            assertEquals(2, restored.libraryDao().getAllOnce().size)
            assertEquals(2, restored.libraryDao().getAllChapterProgress().size)
        } finally {
            old.close()
            target?.close()
            ctx.deleteDatabase(name)
        }
    }

    @Test fun portableBackupMergesStrictlyNewerProgressWithoutOverwritingLocalMetadata() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(ctx, ReaderDatabase::class.java).build()
        try {
            val dao = db.libraryDao()
            val local = LibraryWork.create("MANGA", "migration-fixture", "Local source", "/book", "Local title", null)
                .copy(favorite = true, category = "本机分类", lastChapterUrl = "/old",
                    lastChapterTitle = "旧位置", page = 1, pageCount = 10, lastReadAt = 200L)
            val imported = local.copy(title = "Backup title", favorite = false, category = "备份分类",
                lastChapterUrl = "/new", lastChapterTitle = "新位置", page = 7, pageCount = 20, lastReadAt = 300L)
            val localTie = MangaChapterProgress(local.id, "/tie", "本机未读", 0, 0, 250L, false)
            val localNewer = MangaChapterProgress(local.id, "/local-newer", "本机已读", 4, 5, 400L, true)
            dao.insert(local)
            dao.putChapterProgress(localTie)
            dao.putChapterProgress(localNewer)
            val incomingNew = MangaChapterProgress(local.id, "/new", "新位置", 7, 20, 300L, false)
            val incomingTie = localTie.copy(chapterTitle = "冲突", page = 4, pageCount = 5, completed = true)
            val incomingOld = localNewer.copy(page = 1, completed = false, lastReadAt = 350L)
            val bytes = ReaderBackupManager.encode(emptyList(), listOf(imported), MangaReadingMode.VERTICAL,
                listOf(incomingNew, incomingTie, incomingOld))
            val result = ReaderBackupManager.restoreToDatabase(db, bytes.inputStream())
            assertEquals(1, result.report.workProgressMerged)
            assertEquals(1, result.report.chapterProgressMerged)
            assertEquals(0, result.report.worksAdded)
            val restored = requireNotNull(dao.get(local.id))
            assertEquals(local.copy(lastChapterUrl = "/new", lastChapterTitle = "新位置",
                page = 7, pageCount = 20, lastReadAt = 300L), restored)
            assertEquals(localTie, dao.getChapterProgress(local.id, "/tie"))
            assertEquals(localNewer, dao.getChapterProgress(local.id, "/local-newer"))
            assertEquals(incomingNew, dao.getChapterProgress(local.id, "/new"))
            val equalTimeConflict = ReaderBackupManager.encode(emptyList(),
                listOf(imported.copy(lastChapterUrl = "/equal", lastChapterTitle = "冲突位置", page = 0)),
                MangaReadingMode.VERTICAL)
            val equal = ReaderBackupManager.restoreToDatabase(db, equalTimeConflict.inputStream())
            assertEquals(BackupMergeReport(0, 0, 0, 0), equal.report)
            val oldBackup = ReaderBackupManager.encode(emptyList(), listOf(local), MangaReadingMode.VERTICAL)
            assertEquals(BackupMergeReport(0, 0, 0, 0),
                ReaderBackupManager.restoreToDatabase(db, oldBackup.inputStream()).report)
            assertEquals(BackupMergeReport(0, 0, 0, 0),
                ReaderBackupManager.restoreToDatabase(db, bytes.inputStream()).report)
            assertEquals(restored, dao.get(local.id))
            assertEquals(3, dao.getAllChapterProgress().size)
        } finally {
            db.close()
        }
    }

    @Test fun damagedOrUntrustedBackupCannotPartiallyMutateDatabase() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(ctx, ReaderDatabase::class.java).build()
        try {
            val dao = db.libraryDao()
            val existing = LibraryWork.create("MANGA", "existing", "Fixture", "/local", "Existing title", null)
                .copy(favorite = true, category = "保留", lastChapterUrl = "/local/1",
                    lastChapterTitle = "第一话", page = 2, pageCount = 10, lastReadAt = 100L)
            val progress = MangaChapterProgress(existing.id, "/local/1", "第一话", 2, 10, 100L, false)
            dao.insert(existing)
            dao.putChapterProgress(progress)
            val incoming = LibraryWork.create("NOVEL", "new", "Fixture", "/new", "P55 migration title", null)
            val bytes = ReaderBackupManager.encode(emptyList(), listOf(incoming), MangaReadingMode.RTL)
            val tampered = bytes.decodeToString().replace("P55 migration title", "P55 corrupted title").encodeToByteArray()
            assertFalse(bytes.contentEquals(tampered))
            for (invalid in listOf(tampered, bytes.copyOf(bytes.size / 2))) {
                assertTrue(runCatching { ReaderBackupManager.restoreToDatabase(db, invalid.inputStream()) }.isFailure)
                assertEquals(listOf(existing), dao.getAllOnce())
                assertEquals(listOf(progress), dao.getAllChapterProgress())
                assertTrue(db.sourceDao().getAll().isEmpty())
            }
            val trusted = SourceRecordEntity(
                id = "source", sourceKey = "source", name = "Fixture", sourceUrl = "https://migration.invalid/",
                declaredType = 0, originalEnabled = true, enabled = false, classification = "NOVEL_LEGADO",
                verificationState = "CONTENT_PASSED", rawJson = "{}", sourcePackHash = "fixture",
                sourceIndex = 0, importedAtEpochMs = 1L
            )
            assertTrue(runCatching { db.mergeBackup(listOf(trusted), listOf(incoming)) }.isFailure)
            assertEquals(listOf(existing), dao.getAllOnce())
            assertEquals(listOf(progress), dao.getAllChapterProgress())
            assertTrue(db.sourceDao().getAll().isEmpty())
        } finally {
            db.close()
        }
    }
}
