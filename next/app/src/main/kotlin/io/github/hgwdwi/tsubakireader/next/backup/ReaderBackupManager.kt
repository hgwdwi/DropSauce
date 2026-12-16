package io.github.hgwdwi.tsubakireader.next.backup

import androidx.room.withTransaction
import io.github.hgwdwi.tsubakireader.next.data.BackupMergeReport
import io.github.hgwdwi.tsubakireader.next.data.ReaderDatabase
import io.github.hgwdwi.tsubakireader.next.data.LibraryWork
import io.github.hgwdwi.tsubakireader.next.data.MangaChapterProgress
import io.github.hgwdwi.tsubakireader.next.data.SourceRecordEntity
import io.github.hgwdwi.tsubakireader.next.reader.MangaReadingMode
import io.github.hgwdwi.tsubakireader.next.source.LegadoSourcePackExporter
import io.github.hgwdwi.tsubakireader.next.source.LegadoSourcePackImporter
import io.github.hgwdwi.tsubakireader.next.source.MangaSourcePackExporter
import io.github.hgwdwi.tsubakireader.next.source.MangaSourcePackImporter
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.MessageDigest
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

@Serializable
data class ReaderBackupPayload(
    val schema: String,
    val schemaVersion: Int,
    val createdAtEpochMs: Long,
    val novelSources: JsonArray,
    val pendingSources: JsonArray,
    val mangaSources: JsonArray,
    val library: List<LibraryWork>,
    val mangaReadingMode: String,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val mangaChapterProgress: List<MangaChapterProgress> = emptyList()
)

@Serializable
private data class ReaderBackupEnvelope(
    val format: String,
    val formatVersion: Int,
    val payload: ReaderBackupPayload,
    val sha256: String
)

data class ReaderBackupMergeData(
    val sources: List<SourceRecordEntity>,
    val library: List<LibraryWork>,
    val mangaReadingMode: MangaReadingMode,
    val mangaChapterProgress: List<MangaChapterProgress> = emptyList()
)

data class ReaderBackupRestoreResult(
    val report: BackupMergeReport,
    val mangaReadingMode: MangaReadingMode
)

object ReaderBackupManager {
    private const val FORMAT = "tsubaki-reader-backup"
    private const val VERSION = 1
    const val MAX_BACKUP_BYTES = 20 * 1024 * 1024
    const val MAX_LIBRARY_RECORDS = 10_000
    const val MAX_MANGA_CHAPTER_PROGRESS = 100_000

    private val json = Json {
        prettyPrint = true
        prettyPrintIndent = "  "
        encodeDefaults = true
        ignoreUnknownKeys = false
    }

    /**
     * Read all database-backed backup records in a single Room transaction.
     * A concurrent shelf deletion cannot leave orphan progress in the export.
     * Encoding happens outside the transaction; reader mode is a separate preference.
     */
    suspend fun exportFromDatabase(
        database: ReaderDatabase,
        mangaReadingMode: MangaReadingMode
    ): ByteArray {
        val snapshot = database.withTransaction {
            ReaderBackupMergeData(
                sources = database.sourceDao().getAll(),
                library = database.libraryDao().getAllOnce(),
                mangaReadingMode = mangaReadingMode,
                mangaChapterProgress = database.libraryDao().getAllChapterProgress()
            )
        }
        return encode(snapshot.sources, snapshot.library, snapshot.mangaReadingMode, snapshot.mangaChapterProgress)
    }

    /** Decode and validate the entire untrusted backup before any database mutation. */
    suspend fun restoreToDatabase(database: ReaderDatabase, input: InputStream): ReaderBackupRestoreResult {
        val data = mergeData(decode(input))
        val report = database.mergeBackup(data.sources, data.library, data.mangaChapterProgress)
        return ReaderBackupRestoreResult(report, data.mangaReadingMode)
    }

    fun encode(
        sources: List<SourceRecordEntity>,
        library: List<LibraryWork>,
        mangaReadingMode: MangaReadingMode,
        mangaChapterProgress: List<MangaChapterProgress> = emptyList()
    ): ByteArray {
        require(library.size <= MAX_LIBRARY_RECORDS) { "书架记录超过 10000 条限制" }
        require(mangaChapterProgress.size <= MAX_MANGA_CHAPTER_PROGRESS) {
            "漫画章节进度超过 100000 条限制"
        }
        val novel = sources.filter { it.classification == "NOVEL_LEGADO" }
        val pending = sources.filter { it.classification == "PENDING_REVIEW" }
        val manga = sources.filter { it.classification == "MANGA_NATIVE_JSON" }
        val novelArray = parseArray(LegadoSourcePackExporter.encode(novel))
        val pendingArray = parseArray(LegadoSourcePackExporter.encode(pending))
        val mangaArray = parseArray(MangaSourcePackExporter.encode(manga))
        val payload = ReaderBackupPayload(
            schema = FORMAT,
            schemaVersion = VERSION,
            createdAtEpochMs = System.currentTimeMillis(),
            novelSources = novelArray,
            pendingSources = pendingArray,
            mangaSources = mangaArray,
            library = library,
            mangaReadingMode = mangaReadingMode.name,
            mangaChapterProgress = mangaChapterProgress
        )
        validatePayload(payload)
        val payloadBytes = json.encodeToString(payload).encodeToByteArray()
        val envelope = ReaderBackupEnvelope(FORMAT, VERSION, payload, sha256(payloadBytes))
        val bytes = json.encodeToString(envelope).encodeToByteArray()
        require(bytes.size <= MAX_BACKUP_BYTES) { "完整备份超过 20 MiB 限制" }
        return bytes
    }

    fun decode(input: InputStream): ReaderBackupPayload {
        val bytes = readBounded(input)
        val envelope = json.decodeFromString<ReaderBackupEnvelope>(bytes.decodeToString())
        require(envelope.format == FORMAT && envelope.formatVersion == VERSION) {
            "备份格式或版本不受支持"
        }
        val payloadBytes = json.encodeToString(envelope.payload).encodeToByteArray()
        require(sha256(payloadBytes).equals(envelope.sha256, ignoreCase = true)) {
            "备份 SHA-256 校验失败，文件可能损坏或被修改"
        }
        validatePayload(envelope.payload)
        // Parse both source families before any database mutation.
        sourceRecords(envelope.payload)
        return envelope.payload
    }

    fun sourceRecords(payload: ReaderBackupPayload): List<SourceRecordEntity> {
        val novelBytes = json.encodeToString(payload.novelSources).encodeToByteArray()
        val pendingBytes = json.encodeToString(payload.pendingSources).encodeToByteArray()
        val mangaBytes = json.encodeToString(payload.mangaSources).encodeToByteArray()
        val novel = LegadoSourcePackImporter.parse(novelBytes).first
        val pending = LegadoSourcePackImporter.parse(pendingBytes).first
        val manga = MangaSourcePackImporter.parse(mangaBytes).first
        return (novel + pending + manga).map { source ->
            source.copy(
                enabled = false,
                verificationState = if (source.verificationState == "INVALID_URL") "INVALID_URL"
                    else "IMPORTED_UNVERIFIED",
                mangaAcceptanceJson = ""
            )
        }
    }

    fun mergeData(payload: ReaderBackupPayload): ReaderBackupMergeData =
        ReaderBackupMergeData(
            sources = sourceRecords(payload),
            library = payload.library,
            mangaReadingMode = MangaReadingMode.valueOf(payload.mangaReadingMode),
            mangaChapterProgress = payload.mangaChapterProgress
        )

    private fun validatePayload(payload: ReaderBackupPayload) {
        require(payload.schema == FORMAT && payload.schemaVersion == VERSION) {
            "备份数据格式或版本不受支持"
        }
        require(payload.createdAtEpochMs > 0) { "备份时间戳无效" }
        require(payload.novelSources.size <= LegadoSourcePackImporter.MAX_RECORDS) {
            "备份小说书源数量超过限制"
        }
        require(payload.pendingSources.size <= LegadoSourcePackImporter.MAX_RECORDS) {
            "备份待审核书源数量超过限制"
        }
        require(payload.mangaSources.size <= MangaSourcePackImporter.MAX_RECORDS) {
            "备份漫画源数量超过限制"
        }
        require(payload.library.size <= MAX_LIBRARY_RECORDS) { "书架记录超过 10000 条限制" }
        require(payload.mangaChapterProgress.size <= MAX_MANGA_CHAPTER_PROGRESS) {
            "备份漫画章节进度超过 100000 条限制"
        }
        require(runCatching { MangaReadingMode.valueOf(payload.mangaReadingMode) }.isSuccess) {
            "备份中的漫画阅读模式无效"
        }
        require(payload.novelSources.all { it is JsonObject } && payload.pendingSources.all { it is JsonObject } &&
            payload.mangaSources.all { it is JsonObject }) {
            "备份来源数组包含非对象记录"
        }
        require(payload.library.map { it.id }.distinct().size == payload.library.size) {
            "备份中存在重复书架记录"
        }
        val worksById = payload.library.associateBy { it.id }
        require(payload.mangaChapterProgress.map { it.workId to it.chapterUrl }.distinct().size ==
            payload.mangaChapterProgress.size) { "备份中存在重复章节进度" }
        payload.mangaChapterProgress.forEach { progress ->
            val work = worksById[progress.workId]
            require(work?.family == "MANGA") { "章节进度只能引用备份中的漫画作品" }
            require(progress.chapterUrl.isNotBlank() && progress.chapterUrl.length <= 8192 &&
                progress.chapterTitle.length <= 500 && progress.page >= 0 && progress.pageCount >= 0 &&
                (progress.pageCount == 0 || progress.page < progress.pageCount) && progress.lastReadAt >= 0) {
                "备份中的漫画章节进度无效"
            }
        }
        payload.library.forEach { work ->
            require(work.family == "NOVEL" || work.family == "MANGA") { "书架作品类型无效" }
            require(work.sourceId.isNotBlank() && work.detailUrl.isNotBlank() && work.title.isNotBlank()) {
                "书架作品缺少来源、详情地址或标题"
            }
            require(work.id == LibraryWork.create(
                work.family, work.sourceId, work.sourceName, work.detailUrl, work.title, work.coverUrl
            ).id) { "书架作品身份校验失败" }
            require(work.page >= 0 && work.pageCount >= 0 &&
                (work.pageCount == 0 || work.page < work.pageCount)) { "阅读页码无效" }
            require(work.chapterCount >= 0 && work.lastReadAt >= 0 && work.lastCheckedAt >= 0) {
                "书架记录数值字段无效"
            }
            require(work.title.length <= 500 && work.sourceName.length <= 300 &&
                work.detailUrl.length <= 8192 && work.lastChapterUrl.length <= 8192 &&
                work.lastChapterTitle.length <= 500 && work.category.length <= 100 &&
                (work.author?.length ?: 0) <= 500 && (work.artist?.length ?: 0) <= 500 &&
                work.genresText.length <= 8_000 && (work.description?.length ?: 0) <= 8_000 &&
                (work.publicationStatus?.length ?: 0) <= 120 &&
                work.alternativeTitlesText.length <= 8_000) {
                "书架记录字段长度超过限制"
            }
        }
    }

    private fun parseArray(bytes: ByteArray): JsonArray =
        Json.parseToJsonElement(bytes.decodeToString()) as? JsonArray
            ?: error("内部书源导出格式错误")

    private fun readBounded(input: InputStream): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            require(total <= MAX_BACKUP_BYTES) { "备份文件超过 20 MiB 限制" }
            output.write(buffer, 0, count)
        }
        return output.toByteArray().also { require(it.isNotEmpty()) { "备份文件为空" } }
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
}
