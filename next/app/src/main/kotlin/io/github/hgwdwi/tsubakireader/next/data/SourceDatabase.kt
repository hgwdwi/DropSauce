package io.github.hgwdwi.tsubakireader.next.data

import android.content.Context
import androidx.room.Dao
import androidx.room.ColumnInfo
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "source_records",
    indices = [Index(value = ["sourceKey"])]
)
data class SourceRecordEntity(
    @PrimaryKey val id: String,
    val sourceKey: String,
    val name: String,
    val sourceUrl: String,
    val declaredType: Int,
    val originalEnabled: Boolean,
    val enabled: Boolean = false,
    val classification: String = "PENDING_REVIEW",
    @ColumnInfo(defaultValue = "'UNKNOWN'")
    val ruleCompatibility: String = "UNKNOWN",
    val verificationState: String = "IMPORTED_UNVERIFIED",
    val rawJson: String,
    val sourcePackHash: String,
    val sourceIndex: Int,
    val importedAtEpochMs: Long,
    @ColumnInfo(defaultValue = "''") val mangaAcceptanceJson: String = ""
)

@Dao
interface SourceDao {
    @Query("SELECT * FROM source_records ORDER BY name COLLATE NOCASE, sourceIndex")
    fun observeAll(): Flow<List<SourceRecordEntity>>

    @Query("SELECT * FROM source_records WHERE classification = 'NOVEL_LEGADO' ORDER BY name COLLATE NOCASE, sourceIndex")
    fun observeNovelSources(): Flow<List<SourceRecordEntity>>

    @Query("UPDATE source_records SET verificationState = :state WHERE id = :id")
    suspend fun updateVerificationState(id: String, state: String)

    @Query("UPDATE source_records SET enabled = :enabled WHERE id = :id AND (:enabled = 0 OR (classification = 'NOVEL_LEGADO' AND verificationState = 'CONTENT_PASSED') OR (classification IN ('MANGA_NATIVE_JSON', 'MANGA_MIHO_APK') AND verificationState = 'MANGA_ACCEPTANCE_PASSED' AND mangaAcceptanceJson != ''))")
    suspend fun setEnabled(id: String, enabled: Boolean): Int

    @Query("SELECT COUNT(*) FROM source_records")
    suspend fun count(): Int

    @Query("SELECT * FROM source_records ORDER BY sourceIndex")
    suspend fun getAll(): List<SourceRecordEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(records: List<SourceRecordEntity>): List<Long>

    @Update
    suspend fun updateRecords(records: List<SourceRecordEntity>)

    @Query("DELETE FROM source_records WHERE id = :id")
    suspend fun deleteById(id: String)
}

data class BackupMergeReport(
    val sourcesAdded: Int,
    val worksAdded: Int,
    val chapterProgressMerged: Int = 0,
    val workProgressMerged: Int = 0
)

@Database(
    entities = [SourceRecordEntity::class, LibraryWork::class, MangaChapterProgress::class, MangaReaderResumeEntity::class],
    version = 7,
    exportSchema = true
)
abstract class ReaderDatabase : RoomDatabase() {
    abstract fun sourceDao(): SourceDao
    abstract fun libraryDao(): LibraryDao
    abstract fun mangaReaderResumeDao(): MangaReaderResumeDao

    /**
     * Persists the resume target and shelf chapter progress as one SQLite transaction.
     * A failed shelf write must roll back the corresponding resume-position update.
     */
    suspend fun recordMangaReaderProgress(
        record: MangaReaderResumeEntity,
        work: LibraryWork?,
        pageCount: Int,
    ): Boolean = withTransaction {
        if (work != null) {
            require(record.workId == work.id && record.sourceId == work.sourceId &&
                record.bookKey == work.detailUrl) {
                "漫画恢复记录与书架作品不匹配"
            }
        }
        val committedAt = mangaReaderResumeDao().saveIfNewer(record)
            ?: return@withTransaction false
        if (work != null) {
            libraryDao().recordMangaRead(
                work,
                record.chapterUrl,
                record.chapterTitle,
                record.page,
                pageCount,
                committedAt,
            )
        }
        true
    }

    suspend fun mergeBackup(
        sources: List<SourceRecordEntity>,
        works: List<LibraryWork>,
        chapterProgress: List<MangaChapterProgress> = emptyList()
    ): BackupMergeReport = withTransaction {
        require(sources.all { !it.enabled && it.mangaAcceptanceJson.isBlank() &&
            it.verificationState in setOf("IMPORTED_UNVERIFIED", "INVALID_URL") &&
            it.classification in setOf("NOVEL_LEGADO", "MANGA_NATIVE_JSON", "PENDING_REVIEW") }) {
            "备份恢复只接受停用且未携带验收信任的小说、待审核或原生漫画来源"
        }
        val mangaWorkIds = works.asSequence()
            .filter { it.family == "MANGA" }
            .map { it.id }
            .toHashSet()
        require(chapterProgress.all { it.workId in mangaWorkIds }) {
            "备份章节进度引用了不存在的漫画作品"
        }
        val sourceRows = sourceDao().insertIfAbsent(sources)
        val library = libraryDao()
        val workRows = library.insertIfAbsent(works)
        // Preserve local favorite/category/metadata. Only strictly newer position
        // records may update an existing work; equal timestamps keep local state.
        var workProgressMerged = 0
        works.zip(workRows).forEach { (incoming, rowId) ->
            if (rowId == -1L && incoming.lastReadAt > 0 && incoming.lastChapterUrl.isNotBlank()) {
                workProgressMerged += library.mergeWorkProgressIfNewer(
                    incoming.id, incoming.lastChapterUrl, incoming.lastChapterTitle,
                    incoming.page, incoming.pageCount, incoming.lastReadAt
                )
            }
        }
        val progressMerged = library.mergeChapterProgress(chapterProgress)
        BackupMergeReport(
            sourcesAdded = sourceRows.count { it != -1L },
            worksAdded = workRows.count { it != -1L },
            chapterProgressMerged = progressMerged,
            workProgressMerged = workProgressMerged
        )
    }

    suspend fun reconcileMihonSources(discovered: List<SourceRecordEntity>) = withTransaction {
        val dao = sourceDao()
        val plan = MihonSourceReconciliation.plan(dao.getAll(), discovered)
        if (plan.updates.isNotEmpty()) dao.updateRecords(plan.updates)
        if (plan.inserts.isNotEmpty()) dao.insertIfAbsent(plan.inserts)
        Unit
    }

    suspend fun saveNativeMangaSource(jsonText: String, original: SourceRecordEntity?) = withTransaction {
        val bytes = io.github.hgwdwi.tsubakireader.next.source.MangaCatalogManagement.singleNativeSource(jsonText)
        val candidate = io.github.hgwdwi.tsubakireader.next.source.MangaSourcePackImporter.parse(bytes).first.single()
        val dao = sourceDao()
        val existing = dao.getAll()
        if (original != null) {
            require(original.classification == "MANGA_NATIVE_JSON") { "只能编辑原生漫画来源" }
            require(original.ruleCompatibility !in setOf("GODA_NATIVE_V1", "DUMANWU_NATIVE_V1")) {
                "GoDa / 读漫屋专用协议来源由原生引擎管理，不能按通用 CSS 规则编辑"
            }
            val current = existing.firstOrNull { it.id == original.id }
            require(current == original) { "来源已变更，请关闭编辑器并重新打开" }
            if (candidate.id == original.id) return@withTransaction false
        }
        require(existing.none { it.id == candidate.id }) { "相同漫画来源已存在" }
        check(dao.insertIfAbsent(listOf(candidate)).single() != -1L) { "保存漫画来源失败" }
        if (original != null) dao.deleteById(original.id)
        true
    }

    suspend fun recordMangaAcceptance(
        original: SourceRecordEntity,
        report: io.github.hgwdwi.tsubakireader.next.source.MangaAcceptanceReport
    ) = withTransaction {
        require(report.sourceId == original.id && report.revision == original.sourcePackHash)
        val dao = sourceDao()
        val current = dao.getAll().firstOrNull { it.id == original.id }
        check(current != null && current.classification in setOf("MANGA_NATIVE_JSON", "MANGA_MIHO_APK") &&
            current.rawJson == original.rawJson && current.sourcePackHash == original.sourcePackHash &&
            current.verificationState != "EXTENSION_UNAVAILABLE") { "来源版本已变更，拒绝保存过期验收" }
        dao.updateRecords(listOf(current.copy(
            mangaAcceptanceJson = report.encode(),
            verificationState = if (report.passed) "MANGA_ACCEPTANCE_PASSED" else "MANGA_ACCEPTANCE_FAILED",
            enabled = current.enabled && report.passed
        )))
    }

    companion object {
        internal val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS library_works (id TEXT NOT NULL PRIMARY KEY, family TEXT NOT NULL, sourceId TEXT NOT NULL, sourceName TEXT NOT NULL, detailUrl TEXT NOT NULL, title TEXT NOT NULL, coverUrl TEXT, favorite INTEGER NOT NULL, category TEXT NOT NULL, lastChapterUrl TEXT NOT NULL, lastChapterTitle TEXT NOT NULL, page INTEGER NOT NULL, pageCount INTEGER NOT NULL, chapterCount INTEGER NOT NULL, lastReadAt INTEGER NOT NULL, lastCheckedAt INTEGER NOT NULL, hasUpdate INTEGER NOT NULL, chapterFingerprint TEXT NOT NULL, addedAt INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_library_works_sourceId ON library_works(sourceId)")
            }
        }
        internal val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS manga_reader_resume (" +
                        "id INTEGER NOT NULL PRIMARY KEY, workId TEXT, sourceId TEXT NOT NULL, " +
                        "sourceName TEXT NOT NULL, sourceRevision TEXT NOT NULL, bookKey TEXT NOT NULL, " +
                        "bookTitle TEXT NOT NULL, chapterUrl TEXT NOT NULL, chapterTitle TEXT NOT NULL, " +
                        "chapterOrder INTEGER NOT NULL, page INTEGER NOT NULL, readingMode TEXT NOT NULL, " +
                        "active INTEGER NOT NULL, updatedAtEpochMs INTEGER NOT NULL)"
                )
            }
        }
        internal val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS manga_chapter_progress (" +
                        "workId TEXT NOT NULL, chapterUrl TEXT NOT NULL, chapterTitle TEXT NOT NULL, " +
                        "page INTEGER NOT NULL, pageCount INTEGER NOT NULL, lastReadAt INTEGER NOT NULL, " +
                        "completed INTEGER NOT NULL, PRIMARY KEY(workId, chapterUrl), " +
                        "FOREIGN KEY(workId) REFERENCES library_works(id) ON UPDATE NO ACTION ON DELETE CASCADE)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_manga_chapter_progress_workId " +
                        "ON manga_chapter_progress(workId)"
                )
            }
        }
        internal val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE library_works ADD COLUMN author TEXT")
                db.execSQL("ALTER TABLE library_works ADD COLUMN artist TEXT")
                db.execSQL("ALTER TABLE library_works ADD COLUMN genresText TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE library_works ADD COLUMN description TEXT")
                db.execSQL("ALTER TABLE library_works ADD COLUMN publicationStatus TEXT")
                db.execSQL("ALTER TABLE library_works ADD COLUMN alternativeTitlesText TEXT NOT NULL DEFAULT ''")
            }
        }
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE source_records ADD COLUMN mangaAcceptanceJson TEXT NOT NULL DEFAULT ''")
                db.execSQL("UPDATE source_records SET enabled = 0, verificationState = 'LEGACY_PREVIEW_ONLY' WHERE classification IN ('MANGA_NATIVE_JSON', 'MANGA_MIHO_APK') AND verificationState = 'IMAGE_PIPELINE_PASSED'")
            }
        }
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE source_records ADD COLUMN ruleCompatibility TEXT NOT NULL DEFAULT 'UNKNOWN'"
                )
            }
        }

        @Volatile
        private var instance: ReaderDatabase? = null

        fun get(context: Context): ReaderDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    ReaderDatabase::class.java,
                    "tsubaki-reader-next.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                    .build()
                    .also { instance = it }
            }

        /** Closes and clears the singleton so instrumentation can verify a real database reopen. */
        internal fun closeForInstrumentationTest() {
            synchronized(this) {
                instance?.close()
                instance = null
            }
        }
    }
}
