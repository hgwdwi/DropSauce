package org.koitharu.kotatsu.comic.source.cache

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.koitharu.kotatsu.comic.source.ComicChapter
import org.koitharu.kotatsu.comic.source.mangaWorkshopComicSourceId
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID

@Serializable
internal enum class ComicOfflineBatchJobState {
    QUEUED,
    RUNNING,
    SUCCEEDED,
    PARTIAL_FAILURE,
    CANCELLED,
    FAILED,
}

@Serializable
internal data class ComicOfflineBatchJobChapter(
    val title: String,
    val url: String,
    val ordinal: Int,
)

@Serializable
internal data class ComicOfflineBatchJobFailure(
    val chapterTitle: String,
    val failureType: String,
)

@Serializable
internal data class ComicOfflineBatchJobRecord(
    val id: String,
    val workRequestId: String? = null,
    val schemaVersion: Int = 1,
    val registrySourceId: String,
    val sourceScopeHash: String,
    val workUrl: String,
    val workTitle: String,
    val chapters: List<ComicOfflineBatchJobChapter>,
    val state: ComicOfflineBatchJobState,
    val completedChapters: Int,
    val downloadedPages: Int,
    val totalPages: Int,
    val downloadedBytes: Long,
    val currentChapterTitle: String?,
    val failedChapters: Int,
    val failures: List<ComicOfflineBatchJobFailure>,
    val failureType: String?,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
) {
    val totalChapters: Int
        get() = chapters.size
}

internal class ComicOfflineBatchSourceChangedException :
    IllegalStateException("Comic source configuration changed; create a new download queue")

/**
 * Durable orchestration metadata for WorkManager. Raw source JSON, cookies, headers and the
 * source-scope string are deliberately not persisted; only a SHA-256 source fingerprint is stored.
 *
 * This store is separate from [ComicOfflineChapterStore]: deleting job history must never delete
 * already verified offline page files.
 */
internal class ComicOfflineBatchJobStore(
    private val root: File,
) {

    fun create(
        registrySourceId: String,
        sourceScope: String,
        workUrl: String,
        workTitle: String,
        chapters: List<ComicChapter>,
    ): ComicOfflineBatchJobRecord = synchronized(guard) {
        cleanTemporaryFiles()
        require(UUID_PATTERN.matches(registrySourceId))
        UUID.fromString(registrySourceId)
        require(sourceScope.isNotBlank() && sourceScope.length <= MAX_SOURCE_SCOPE_LENGTH)
        val sourceId = mangaWorkshopComicSourceId(registrySourceId)
        validateWork(workUrl, workTitle)
        require(chapters.isNotEmpty() && chapters.size <= MAX_BATCH_CHAPTERS)
        require(chapters.all { chapter ->
            chapter.sourceId == sourceId &&
                chapter.workUrl == workUrl &&
                chapter.title.isNotBlank() && chapter.title.length <= MAX_TITLE_LENGTH &&
                chapter.url.length in 1..MAX_URL_LENGTH &&
                isSafeSameOriginUrl(workUrl, chapter.url) &&
                chapter.ordinal in 0..MAX_CHAPTER_ORDINAL
        }) { "Invalid or mixed comic batch chapters" }
        require(chapters.map { it.url }.distinct().size == chapters.size) { "Duplicate chapter URL" }
        require(chapters.map { it.ordinal }.distinct().size == chapters.size) { "Duplicate chapter ordinal" }
        val existingFiles = root.listFiles { file ->
            file.isFile && file.extension == FILE_EXTENSION
        }.orEmpty()
        require(existingFiles.size < MAX_JOBS) { "Too many retained comic download jobs" }
        require(existingFiles.none { file ->
            val existing = read(file)
            existing.registrySourceId == registrySourceId &&
                existing.workUrl == workUrl &&
                existing.state in ACTIVE_STATES
        }) { "A background download queue for this comic work is already active" }

        val now = System.currentTimeMillis()
        val record = ComicOfflineBatchJobRecord(
            id = UUID.randomUUID().toString(),
            registrySourceId = registrySourceId,
            sourceScopeHash = fingerprint(sourceScope),
            workUrl = workUrl,
            workTitle = workTitle,
            chapters = chapters.sortedBy(ComicChapter::ordinal).map {
                ComicOfflineBatchJobChapter(it.title, it.url, it.ordinal)
            },
            state = ComicOfflineBatchJobState.QUEUED,
            completedChapters = 0,
            downloadedPages = 0,
            totalPages = 0,
            downloadedBytes = 0L,
            currentChapterTitle = null,
            failedChapters = 0,
            failures = emptyList(),
            failureType = null,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        )
        validateRecord(record)
        write(record)
        record
    }

    fun get(id: String): ComicOfflineBatchJobRecord? = synchronized(guard) {
        val file = fileFor(id)
        if (!file.isFile) null else read(file).also { require(it.id == id) }
    }

    fun requireSourceScopeMatches(id: String, sourceScope: String) = synchronized(guard) {
        val record = get(id) ?: error("Comic download job does not exist")
        if (fingerprint(sourceScope) != record.sourceScopeHash) {
            throw ComicOfflineBatchSourceChangedException()
        }
    }

    fun list(): List<ComicOfflineBatchJobRecord> = synchronized(guard) {
        if (!root.exists()) return@synchronized emptyList()
        require(root.isDirectory) { "Comic job path is not a directory" }
        cleanTemporaryFiles()
        val files = root.listFiles { file -> file.isFile && file.extension == FILE_EXTENSION }
            ?: error("Cannot list comic download jobs")
        require(files.size <= MAX_JOBS) { "Comic job history exceeds its limit" }
        files.map(::read).sortedByDescending(ComicOfflineBatchJobRecord::updatedAtEpochMillis)
    }

    fun setWorkRequestId(id: String, workRequestId: String): ComicOfflineBatchJobRecord {
        require(UUID_PATTERN.matches(workRequestId))
        UUID.fromString(workRequestId)
        return update(id) { current -> current.copy(workRequestId = workRequestId) }
    }

    fun markRunning(id: String): ComicOfflineBatchJobRecord = update(id) { current ->
        require(current.state == ComicOfflineBatchJobState.QUEUED ||
            current.state == ComicOfflineBatchJobState.RUNNING) {
            "Comic download job is not runnable"
        }
        current.copy(state = ComicOfflineBatchJobState.RUNNING, failureType = null)
    }

    fun updateProgress(
        id: String,
        progress: ComicOfflineBatchDownloadProgress,
    ): ComicOfflineBatchJobRecord = update(id) { current ->
        require(current.state == ComicOfflineBatchJobState.RUNNING)
        require(progress.totalChapters == current.totalChapters)
        require(progress.completedChapters in 0..current.totalChapters)
        require(progress.downloadedPages >= 0 && progress.totalPages >= progress.downloadedPages)
        require(progress.downloadedBytes >= 0L)
        require(progress.failedChapters in 0..current.totalChapters)
        require(progress.currentChapterTitle == null ||
            (progress.currentChapterTitle.isNotBlank() && progress.currentChapterTitle.length <= MAX_TITLE_LENGTH))
        current.copy(
            completedChapters = progress.completedChapters,
            downloadedPages = progress.downloadedPages,
            totalPages = progress.totalPages,
            downloadedBytes = progress.downloadedBytes,
            currentChapterTitle = progress.currentChapterTitle,
            failedChapters = progress.failedChapters,
        )
    }

    fun markCompleted(
        id: String,
        result: ComicOfflineBatchDownloadResult,
    ): ComicOfflineBatchJobRecord = update(id) { current ->
        require(current.state == ComicOfflineBatchJobState.RUNNING)
        require(result.totalChapters == current.totalChapters)
        require(result.completedChapters in 0..current.totalChapters)
        require(result.downloadedPages >= 0 && result.totalPages >= result.downloadedPages)
        require(result.downloadedBytes >= 0L && result.failures.size <= current.totalChapters)
        val failures = result.failures.map {
            ComicOfflineBatchJobFailure(
                chapterTitle = it.chapterTitle.take(MAX_TITLE_LENGTH),
                failureType = it.failureType.take(MAX_FAILURE_TYPE_LENGTH).ifBlank { "Exception" },
            )
        }
        current.copy(
            state = if (result.isComplete) ComicOfflineBatchJobState.SUCCEEDED
            else ComicOfflineBatchJobState.PARTIAL_FAILURE,
            completedChapters = result.completedChapters,
            downloadedPages = result.downloadedPages,
            totalPages = result.totalPages,
            downloadedBytes = result.downloadedBytes,
            currentChapterTitle = null,
            failedChapters = failures.size,
            failures = failures,
            failureType = null,
        )
    }

    fun markCancelled(id: String): ComicOfflineBatchJobRecord = update(id) { current ->
        require(current.state == ComicOfflineBatchJobState.RUNNING ||
            current.state == ComicOfflineBatchJobState.QUEUED ||
            current.state == ComicOfflineBatchJobState.CANCELLED)
        current.copy(state = ComicOfflineBatchJobState.CANCELLED, currentChapterTitle = null)
    }

    fun markFailed(id: String, failureType: String): ComicOfflineBatchJobRecord = update(id) { current ->
        if (current.state in TERMINAL_STATES) {
            current
        } else {
            current.copy(
                state = ComicOfflineBatchJobState.FAILED,
                currentChapterTitle = null,
                failureType = failureType.take(MAX_FAILURE_TYPE_LENGTH).ifBlank { "Exception" },
            )
        }
    }

    fun prepareRetry(id: String): ComicOfflineBatchJobRecord = update(id) { current ->
        require(current.state in setOf(
            ComicOfflineBatchJobState.PARTIAL_FAILURE,
            ComicOfflineBatchJobState.CANCELLED,
            ComicOfflineBatchJobState.FAILED,
        )) { "Only a finished or cancelled comic job can be retried" }
        require(current.failureType != SOURCE_CHANGED_FAILURE_TYPE) {
            "Source configuration changed; create a new download queue"
        }
        current.copy(
            state = ComicOfflineBatchJobState.QUEUED,
            workRequestId = null,
            completedChapters = 0,
            downloadedPages = 0,
            totalPages = 0,
            downloadedBytes = 0L,
            currentChapterTitle = null,
            failedChapters = 0,
            failures = emptyList(),
            failureType = null,
        )
    }

    /** Removes only orchestration metadata. Offline page data is never touched. */
    fun delete(id: String): Boolean = synchronized(guard) {
        val file = fileFor(id)
        !file.exists() || file.delete()
    }

    private fun update(
        id: String,
        transform: (ComicOfflineBatchJobRecord) -> ComicOfflineBatchJobRecord,
    ): ComicOfflineBatchJobRecord = synchronized(guard) {
        val file = fileFor(id)
        require(file.isFile) { "Comic download job does not exist" }
        val current = read(file)
        val next = transform(current).copy(updatedAtEpochMillis = System.currentTimeMillis())
        validateRecord(next)
        write(next)
        next
    }

    private fun write(record: ComicOfflineBatchJobRecord) {
        validateRecord(record)
        val bytes = JSON.encodeToString(ComicOfflineBatchJobRecord.serializer(), record)
            .toByteArray(Charsets.UTF_8)
        require(bytes.size in 1..MAX_JOB_BYTES) { "Comic download job record exceeds its size limit" }
        require(root.isDirectory || root.mkdirs()) { "Cannot create comic download job directory" }
        val destination = fileFor(record.id)
        val temp = File.createTempFile("comic-job-", ".tmp", root)
        try {
            temp.outputStream().use { output ->
                output.write(bytes)
                output.fd.sync()
            }
            try {
                Files.move(
                    temp.toPath(),
                    destination.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            temp.delete()
        }
    }

    private fun read(file: File): ComicOfflineBatchJobRecord {
        require(file.length() in 1..MAX_JOB_BYTES.toLong()) { "Invalid comic job record size" }
        val record = JSON.decodeFromString(
            ComicOfflineBatchJobRecord.serializer(),
            file.readText(Charsets.UTF_8),
        )
        require(file.name == "${record.id}.$FILE_EXTENSION")
        validateRecord(record)
        return record
    }

    private fun validateRecord(record: ComicOfflineBatchJobRecord) {
        require(record.schemaVersion == CURRENT_SCHEMA_VERSION)
        require(UUID_PATTERN.matches(record.id))
        UUID.fromString(record.id)
        require(record.workRequestId == null || UUID_PATTERN.matches(record.workRequestId))
        record.workRequestId?.let { UUID.fromString(it) }
        require(UUID_PATTERN.matches(record.registrySourceId))
        UUID.fromString(record.registrySourceId)
        require(SHA256_PATTERN.matches(record.sourceScopeHash))
        validateWork(record.workUrl, record.workTitle)
        require(record.chapters.isNotEmpty() && record.chapters.size <= MAX_BATCH_CHAPTERS)
        require(record.chapters.all { chapter ->
            chapter.title.isNotBlank() && chapter.title.length <= MAX_TITLE_LENGTH &&
                chapter.url.length in 1..MAX_URL_LENGTH &&
                isSafeSameOriginUrl(record.workUrl, chapter.url) &&
                chapter.ordinal in 0..MAX_CHAPTER_ORDINAL
        })
        require(record.chapters.map { it.url }.distinct().size == record.chapters.size)
        require(record.chapters.map { it.ordinal }.distinct().size == record.chapters.size)
        require(record.completedChapters in 0..record.totalChapters)
        require(record.downloadedPages >= 0 && record.totalPages >= record.downloadedPages)
        require(record.downloadedBytes >= 0L)
        require(record.failedChapters in 0..record.totalChapters)
        require(record.failures.size <= record.totalChapters)
        require(record.failures.all {
            it.chapterTitle.isNotBlank() && it.chapterTitle.length <= MAX_TITLE_LENGTH &&
                it.failureType.isNotBlank() && it.failureType.length <= MAX_FAILURE_TYPE_LENGTH
        })
        require(record.failureType == null || record.failureType.length <= MAX_FAILURE_TYPE_LENGTH)
        require(record.currentChapterTitle == null ||
            (record.currentChapterTitle.isNotBlank() && record.currentChapterTitle.length <= MAX_TITLE_LENGTH))
        require(record.createdAtEpochMillis > 0 && record.updatedAtEpochMillis >= record.createdAtEpochMillis)
    }

    private fun validateWork(workUrl: String, workTitle: String) {
        require(workTitle.isNotBlank() && workTitle.length <= MAX_TITLE_LENGTH)
        require(workUrl.length in 1..MAX_URL_LENGTH)
        require(workUrl.toHttpUrlOrNull()?.let { it.isSafeHttpsUrl() } == true) {
            "Comic work URL must be a safe HTTPS URL"
        }
    }

    private fun isSafeSameOriginUrl(base: String, candidate: String): Boolean {
        val baseUrl = base.toHttpUrlOrNull() ?: return false
        val candidateUrl = candidate.toHttpUrlOrNull() ?: return false
        return baseUrl.isSafeHttpsUrl() && candidateUrl.isSafeHttpsUrl() &&
            baseUrl.host == candidateUrl.host && baseUrl.port == candidateUrl.port
    }

    private fun HttpUrl.isSafeHttpsUrl(): Boolean =
        isHttps && username.isEmpty() && password.isEmpty() && fragment == null

    private fun cleanTemporaryFiles() {
        if (!root.isDirectory) return
        root.listFiles { file ->
            file.isFile && file.name.startsWith("comic-job-") && file.extension == "tmp"
        }?.forEach { it.delete() }
    }

    private fun fileFor(id: String): File {
        require(UUID_PATTERN.matches(id))
        UUID.fromString(id)
        return File(root, "$id.$FILE_EXTENSION")
    }

    companion object {
        private val guard = Any()
        private val JSON = Json {
            encodeDefaults = true
            ignoreUnknownKeys = false
        }
        private const val FILE_EXTENSION = "json"
        private const val CURRENT_SCHEMA_VERSION = 1
        private val SOURCE_CHANGED_FAILURE_TYPE = ComicOfflineBatchSourceChangedException::class.java.simpleName
        private val ACTIVE_STATES = setOf(
            ComicOfflineBatchJobState.QUEUED,
            ComicOfflineBatchJobState.RUNNING,
        )
        private val TERMINAL_STATES = setOf(
            ComicOfflineBatchJobState.SUCCEEDED,
            ComicOfflineBatchJobState.PARTIAL_FAILURE,
            ComicOfflineBatchJobState.CANCELLED,
            ComicOfflineBatchJobState.FAILED,
        )
        private const val MAX_JOBS = 50
        private const val MAX_JOB_BYTES = 2 * 1024 * 1024
        private const val MAX_BATCH_CHAPTERS = 100
        private const val MAX_CHAPTER_ORDINAL = 10_000
        private const val MAX_TITLE_LENGTH = 300
        private const val MAX_URL_LENGTH = 8192
        private const val MAX_SOURCE_SCOPE_LENGTH = 131_072
        private const val MAX_FAILURE_TYPE_LENGTH = 128
        private val UUID_PATTERN = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
        private val SHA256_PATTERN = Regex("[0-9a-f]{64}")

        fun fingerprint(sourceScope: String): String {
            require(sourceScope.isNotBlank() && sourceScope.length <= MAX_SOURCE_SCOPE_LENGTH)
            return MessageDigest.getInstance("SHA-256")
                .digest(sourceScope.toByteArray(Charsets.UTF_8))
                .joinToString("") { byte -> (byte.toInt() and 0xff).toString(16).padStart(2, '0') }
        }
    }
}
