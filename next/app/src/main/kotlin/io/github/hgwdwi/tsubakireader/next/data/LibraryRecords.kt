@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package io.github.hgwdwi.tsubakireader.next.data

import androidx.room.*
import io.github.hgwdwi.tsubakireader.next.reader.readerKey
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.Serializable

/** Identity is scoped to the exact source and original work URL, never just a title. */
@Serializable
@Entity(tableName = "library_works", indices = [Index("sourceId")])
data class LibraryWork(
    @PrimaryKey val id: String,
    val family: String,
    val sourceId: String,
    val sourceName: String,
    val detailUrl: String,
    val title: String,
    val coverUrl: String?,
    val favorite: Boolean = false,
    val category: String = "",
    val lastChapterUrl: String = "",
    val lastChapterTitle: String = "",
    val page: Int = 0,
    val pageCount: Int = 0,
    val chapterCount: Int = 0,
    val lastReadAt: Long = 0,
    val lastCheckedAt: Long = 0,
    val hasUpdate: Boolean = false,
    val chapterFingerprint: String = "",
    val addedAt: Long = System.currentTimeMillis(),
    @EncodeDefault(EncodeDefault.Mode.NEVER) val author: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val artist: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    @ColumnInfo(defaultValue = "''") val genresText: String = "",
    @EncodeDefault(EncodeDefault.Mode.NEVER) val description: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val publicationStatus: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    @ColumnInfo(defaultValue = "''") val alternativeTitlesText: String = ""
) {
    companion object {
        fun create(
            family: String,
            sourceId: String,
            sourceName: String,
            detailUrl: String,
            title: String,
            coverUrl: String?,
            author: String? = null,
            artist: String? = null,
            genres: List<String> = emptyList(),
            description: String? = null,
            publicationStatus: String? = null,
            alternativeTitles: List<String> = emptyList()
        ): LibraryWork {
            require(family == "NOVEL" || family == "MANGA")
            require(sourceId.isNotBlank() && detailUrl.isNotBlank() && title.isNotBlank())
            fun compact(values: List<String>) = values.asSequence()
                .map(String::trim).filter(String::isNotBlank).distinct().take(50)
                .joinToString("、") { it.take(160) }
            return LibraryWork(
                id = readerKey(family, sourceId, detailUrl),
                family = family,
                sourceId = sourceId,
                sourceName = sourceName,
                detailUrl = detailUrl,
                title = title,
                coverUrl = coverUrl,
                author = author?.trim()?.takeIf(String::isNotBlank)?.take(500),
                artist = artist?.trim()?.takeIf(String::isNotBlank)?.take(500),
                genresText = compact(genres),
                description = description?.trim()?.takeIf(String::isNotBlank)?.take(8_000),
                publicationStatus = publicationStatus?.trim()?.takeIf(String::isNotBlank)?.take(120),
                alternativeTitlesText = compact(alternativeTitles)
            )
        }
    }
}

@Serializable
@Entity(
    tableName = "manga_chapter_progress",
    primaryKeys = ["workId", "chapterUrl"],
    foreignKeys = [
        ForeignKey(
            entity = LibraryWork::class,
            parentColumns = ["id"],
            childColumns = ["workId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("workId")]
)
data class MangaChapterProgress(
    val workId: String,
    val chapterUrl: String,
    val chapterTitle: String,
    val page: Int,
    val pageCount: Int,
    val lastReadAt: Long,
    val completed: Boolean
)

@Entity(tableName = "manga_reader_resume")
data class MangaReaderResumeEntity(
    @PrimaryKey val id: Int = 1,
    val workId: String?,
    val sourceId: String,
    val sourceName: String,
    val sourceRevision: String,
    val bookKey: String,
    val bookTitle: String,
    val chapterUrl: String,
    val chapterTitle: String,
    val chapterOrder: Int,
    val page: Int,
    val readingMode: String,
    val active: Boolean = true,
    val updatedAtEpochMs: Long
)

@Dao
abstract class MangaReaderResumeDao {
    @Query("SELECT * FROM manga_reader_resume WHERE id = 1")
    abstract suspend fun get(): MangaReaderResumeEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun put(record: MangaReaderResumeEntity)

    @Query(
        "UPDATE manga_reader_resume SET active = 0, " +
            "updatedAtEpochMs = CASE WHEN updatedAtEpochMs >= :atEpochMs " +
            "THEN updatedAtEpochMs + 1 ELSE :atEpochMs END WHERE id = 1"
    )
    abstract suspend fun markInactive(atEpochMs: Long): Int

    @Query("DELETE FROM manga_reader_resume WHERE id = 1")
    abstract suspend fun delete()

    /** A newly opened chapter supersedes any older active or dismissed intent. */
    @Transaction
    open suspend fun begin(record: MangaReaderResumeEntity) {
        val previous = get()
        val timestamp = maxOf(record.updatedAtEpochMs, (previous?.updatedAtEpochMs ?: 0L) + 1L)
        put(record.copy(id = 1, active = true, updatedAtEpochMs = timestamp))
    }

    /**
     * Progress callbacks can arrive out of order. Ignore callbacks after an explicit close,
     * and reject stale callbacks from a previous source, work, source revision, or chapter.
     */
    @Transaction
    open suspend fun saveIfNewer(record: MangaReaderResumeEntity): Long? {
        val previous = get()
        val sameResumeTarget = previous != null &&
            previous.sourceId == record.sourceId &&
            previous.sourceRevision == record.sourceRevision &&
            previous.bookKey == record.bookKey &&
            previous.chapterUrl == record.chapterUrl
        if (previous == null ||
            (previous.active && sameResumeTarget && record.updatedAtEpochMs >= previous.updatedAtEpochMs)
        ) {
            val timestamp = maxOf(record.updatedAtEpochMs, (previous?.updatedAtEpochMs ?: 0L) + 1L)
            put(record.copy(id = 1, active = true, updatedAtEpochMs = timestamp))
            return timestamp
        }
        return null
    }
}

@Dao
abstract class LibraryDao {
    @Query("SELECT * FROM library_works ORDER BY lastReadAt DESC, addedAt DESC")
    abstract fun observeAll(): Flow<List<LibraryWork>>
    @Query("SELECT * FROM library_works WHERE id = :id")
    abstract suspend fun get(id: String): LibraryWork?
    @Query("SELECT * FROM library_works ORDER BY addedAt DESC")
    abstract suspend fun getAllOnce(): List<LibraryWork>
    @Query("SELECT * FROM manga_chapter_progress WHERE workId = :workId ORDER BY lastReadAt DESC, chapterUrl")
    abstract fun observeChapterProgress(workId: String): Flow<List<MangaChapterProgress>>
    @Query("SELECT * FROM manga_chapter_progress WHERE workId = :workId AND chapterUrl = :chapterUrl")
    abstract suspend fun getChapterProgress(workId: String, chapterUrl: String): MangaChapterProgress?
    @Query("SELECT * FROM manga_chapter_progress ORDER BY lastReadAt DESC, workId, chapterUrl")
    abstract suspend fun getAllChapterProgress(): List<MangaChapterProgress>
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putChapterProgress(progress: MangaChapterProgress)
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertIfAbsent(works: List<LibraryWork>): List<Long>
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insert(work: LibraryWork): Long
    @Query("UPDATE library_works SET title = :title, coverUrl = :cover, sourceName = :source, author = :author, artist = :artist, genresText = :genres, description = :description, publicationStatus = :status, alternativeTitlesText = :alternativeTitles WHERE id = :id")
    abstract suspend fun updateMetadata(
        id: String, title: String, cover: String?, source: String,
        author: String?, artist: String?, genres: String, description: String?,
        status: String?, alternativeTitles: String
    )
    @Query("UPDATE library_works SET favorite = :favorite WHERE id = :id")
    abstract suspend fun favorite(id: String, favorite: Boolean)
    @Query("UPDATE library_works SET category = :category WHERE id = :id")
    abstract suspend fun categorize(id: String, category: String)
    @Query("UPDATE library_works SET lastChapterUrl = :chapterUrl, lastChapterTitle = :chapterTitle, page = :page, pageCount = :pages, lastReadAt = :at WHERE id = :id AND lastReadAt <= :at")
    abstract suspend fun updateProgress(id: String, chapterUrl: String, chapterTitle: String, page: Int, pages: Int, at: Long)
    // Import-specific strict comparison: equal timestamps are ambiguous and keep
    // the local record. Live reader callbacks retain their existing behavior.
    @Query("UPDATE library_works SET lastChapterUrl = :chapterUrl, lastChapterTitle = :chapterTitle, page = :page, pageCount = :pages, lastReadAt = :at WHERE id = :id AND lastReadAt < :at")
    abstract suspend fun mergeWorkProgressIfNewer(id: String, chapterUrl: String, chapterTitle: String, page: Int, pages: Int, at: Long): Int
    @Query("UPDATE library_works SET chapterCount = :count, chapterFingerprint = :fingerprint, lastCheckedAt = :at, hasUpdate = CASE WHEN chapterFingerprint != '' AND chapterFingerprint != :fingerprint THEN 1 ELSE hasUpdate END WHERE id = :id AND lastCheckedAt <= :at")
    abstract suspend fun updateDirectory(id: String, count: Int, fingerprint: String, at: Long)
    @Query("UPDATE library_works SET hasUpdate = 0 WHERE id = :id")
    abstract suspend fun acknowledgeUpdate(id: String)
    @Query("DELETE FROM library_works WHERE id = :id")
    abstract suspend fun delete(id: String)

    @Transaction
    open suspend fun remember(work: LibraryWork) {
        insert(work)
        updateMetadata(
            work.id, work.title, work.coverUrl, work.sourceName,
            work.author, work.artist, work.genresText, work.description,
            work.publicationStatus, work.alternativeTitlesText
        )
    }
    @Transaction
    open suspend fun recordRead(work: LibraryWork, chapterUrl: String, chapterTitle: String,
                                page: Int, pages: Int, at: Long) {
        require(chapterUrl.isNotBlank() && page >= 0 && pages >= 0)
        remember(work)
        updateProgress(work.id, chapterUrl, chapterTitle,
            if (pages > 0) page.coerceAtMost(pages - 1) else 0, pages, at)
    }

    @Transaction
    open suspend fun recordMangaRead(
        work: LibraryWork,
        chapterUrl: String,
        chapterTitle: String,
        page: Int,
        pages: Int,
        at: Long
    ) {
        require(work.family == "MANGA") { "章节级漫画进度只能关联漫画作品" }
        require(chapterUrl.isNotBlank() && chapterUrl.length <= 8192 && page >= 0 && pages >= 0 && at >= 0)
        val safePage = if (pages > 0) page.coerceAtMost(pages - 1) else 0
        remember(work)
        val previous = getChapterProgress(work.id, chapterUrl)
        if (previous == null || previous.lastReadAt <= at) {
            putChapterProgress(
                MangaChapterProgress(
                    workId = work.id,
                    chapterUrl = chapterUrl,
                    chapterTitle = chapterTitle.take(500),
                    page = safePage,
                    pageCount = pages,
                    lastReadAt = at,
                    completed = pages > 0 && safePage == pages - 1
                )
            )
        }
        updateProgress(work.id, chapterUrl, chapterTitle, safePage, pages, at)
    }

    @Transaction
    open suspend fun setMangaChapterReadState(
        work: LibraryWork,
        chapterUrl: String,
        chapterTitle: String,
        completed: Boolean,
        at: Long
    ) {
        require(work.family == "MANGA") { "章节状态只能关联漫画作品" }
        require(work.id.isNotBlank() && chapterUrl.isNotBlank() && chapterUrl.length <= 8192 &&
            chapterTitle.length <= 500 && at >= 0)
        remember(work)
        val previous = getChapterProgress(work.id, chapterUrl)
        if (previous == null || previous.lastReadAt <= at) {
            putChapterProgress(
                MangaChapterProgress(
                    workId = work.id,
                    chapterUrl = chapterUrl,
                    chapterTitle = chapterTitle,
                    page = 0,
                    pageCount = 0,
                    lastReadAt = at,
                    completed = completed
                )
            )
        }
    }

    @Transaction
    open suspend fun mergeChapterProgress(records: List<MangaChapterProgress>): Int {
        var merged = 0
        records.forEach { incoming ->
            val current = getChapterProgress(incoming.workId, incoming.chapterUrl)
            if (current == null || current.lastReadAt < incoming.lastReadAt) {
                putChapterProgress(incoming)
                merged++
            }
        }
        return merged
    }
}

internal fun chapterFingerprint(urls: List<String>): String =
    readerKey(*urls.distinct().sorted().toTypedArray())

enum class LibraryFilter(val label: String) {
    ALL("全部"), FAVORITES("收藏"), HISTORY("历史"), NOVELS("小说"), MANGA("漫画"), UPDATES("目录变化")
}
enum class LibrarySort(val label: String) { RECENT("最近阅读"), TITLE("书名"), ADDED("添加时间") }

fun filterLibrary(works: List<LibraryWork>, filter: LibraryFilter, sort: LibrarySort,
                  query: String, category: String?): List<LibraryWork> {
    val q = query.trim()
    val rows = works.filter {
        (category == null || it.category == category) &&
        (q.isBlank() || it.title.contains(q, true) || it.sourceName.contains(q, true) ||
            it.category.contains(q, true) || it.author.orEmpty().contains(q, true) ||
            it.artist.orEmpty().contains(q, true) || it.genresText.contains(q, true) ||
            it.alternativeTitlesText.contains(q, true)) &&
        when (filter) {
            LibraryFilter.ALL -> true
            LibraryFilter.FAVORITES -> it.favorite
            LibraryFilter.HISTORY -> it.lastReadAt > 0
            LibraryFilter.NOVELS -> it.family == "NOVEL"
            LibraryFilter.MANGA -> it.family == "MANGA"
            LibraryFilter.UPDATES -> it.hasUpdate
        }
    }
    return when (sort) {
        LibrarySort.RECENT -> rows.sortedWith(compareByDescending<LibraryWork> { it.lastReadAt }.thenByDescending { it.addedAt }.thenBy { it.id })
        LibrarySort.TITLE -> rows.sortedWith(compareBy<LibraryWork> { it.title.lowercase() }.thenBy { it.id })
        LibrarySort.ADDED -> rows.sortedWith(compareByDescending<LibraryWork> { it.addedAt }.thenBy { it.id })
    }
}
