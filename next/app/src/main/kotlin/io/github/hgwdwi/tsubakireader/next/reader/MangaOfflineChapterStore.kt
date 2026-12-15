package io.github.hgwdwi.tsubakireader.next.reader

import android.content.Context
import io.github.hgwdwi.tsubakireader.next.source.MangaImageDecoder
import io.github.hgwdwi.tsubakireader.next.source.MangaPageRef
import java.util.Base64
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

data class MangaOfflineDownloadReport(
    val pageCount: Int,
    val bytes: Long,
    val alreadyDownloaded: Boolean
)

data class MangaOfflineChapterInfo(
    val chapterKey: String,
    val sourceId: String,
    val sourceName: String,
    val sourceRevision: String,
    val bookKey: String,
    val bookTitle: String,
    val chapterUrl: String,
    val chapterTitle: String,
    val pageCount: Int,
    val bytes: Long,
    val downloadedAtEpochMs: Long
)

data class MangaOfflineStorageSnapshot(
    val chapters: List<MangaOfflineChapterInfo>,
    val usedBytes: Long,
    val limitBytes: Long
)

/**
 * Persistent, app-private chapter downloads. Unlike the reader cache this directory is
 * under filesDir, is not pruned, and is only removed by an explicit delete operation.
 *
 * A chapter becomes visible as downloaded only after every page has been fetched,
 * decoded, atomically written, and a complete manifest has been committed by renaming
 * the staging directory.
 */
class MangaOfflineChapterStore(context: Context) {
    private val root = File(context.applicationContext.filesDir, "manga-offline-v1")
    val storageLimitBytes: Long get() = MAX_TOTAL_BYTES

    fun chapterKey(sourceId: String, revision: String, bookKey: String, chapterUrl: String): String =
        readerKey(sourceId, revision, bookKey, chapterUrl)

    suspend fun snapshot(): MangaOfflineStorageSnapshot = withContext(Dispatchers.IO) {
        val chapters = root.listFiles().orEmpty()
            .asSequence()
            .filter { it.isDirectory && it.name.matches(Regex("[a-f0-9]{64}")) }
            .mapNotNull { directory ->
                if (!isDownloaded(directory.name)) return@mapNotNull null
                val manifest = readManifest(directory) ?: return@mapNotNull null
                val imageBytes = directory.listFiles().orEmpty()
                    .filter { it.isFile && it.extension == "img" }
                    .sumOf { it.length() }
                MangaOfflineChapterInfo(
                    chapterKey = directory.name,
                    sourceId = decodeManifestValue(manifest["sourceId"]),
                    sourceName = decodeManifestValue(manifest["sourceName"]).ifBlank { "未知来源" },
                    sourceRevision = decodeManifestValue(manifest["sourceRevision"]),
                    bookKey = decodeManifestValue(manifest["bookKey"]),
                    bookTitle = decodeManifestValue(manifest["bookTitle"]).ifBlank { "未知作品" },
                    chapterUrl = decodeManifestValue(manifest["chapterUrl"]),
                    chapterTitle = decodeManifestValue(manifest["chapterTitle"]).ifBlank { "未知章节" },
                    pageCount = manifest["pageCount"]?.toIntOrNull() ?: 0,
                    bytes = imageBytes,
                    downloadedAtEpochMs = manifest["downloadedAtEpochMs"]?.toLongOrNull()
                        ?.takeIf { it > 0L } ?: directory.lastModified()
                )
            }
            .sortedByDescending { it.downloadedAtEpochMs }
            .toList()
        MangaOfflineStorageSnapshot(
            chapters = chapters,
            usedBytes = chapters.sumOf { it.bytes },
            limitBytes = MAX_TOTAL_BYTES
        )
    }

    fun isDownloaded(chapterKey: String): Boolean {
        if (!chapterKey.matches(Regex("[a-f0-9]{64}"))) return false
        val directory = File(root, chapterKey)
        val manifest = readManifest(directory) ?: return false
        if (manifest["format"] != FORMAT_VERSION || manifest["chapterKey"] != chapterKey) return false
        val pageNumbers = parsePageNumbers(manifest["pages"]) ?: return false
        val count = manifest["pageCount"]?.toIntOrNull() ?: return false
        if (count <= 0 || count != pageNumbers.size || count > MAX_PAGES) return false
        val refsFile = File(directory, "pages.txt")
        if (!refsFile.isFile || refsFile.length() !in 1..MAX_PAGE_REFS_BYTES.toLong()) return false
        return pageNumbers.all { number ->
            val file = File(directory, "$number.img")
            file.isFile && file.length() in 1..MAX_IMAGE_BYTES.toLong()
        }
    }

    fun isDownloaded(session: MangaReaderSession): Boolean {
        if (!isDownloaded(session.chapterKey)) return false
        val manifest = readManifest(File(root, session.chapterKey)) ?: return false
        val stored = parsePageNumbers(manifest["pages"]) ?: return false
        return stored == session.pages.map { it.pageNumber }
    }

    suspend fun download(
        session: MangaReaderSession,
        onProgress: suspend (completed: Int, total: Int, bytes: Long) -> Unit = { _, _, _ -> }
    ): MangaOfflineDownloadReport = withContext(Dispatchers.IO) {
        require(session.pages.size in 1..MAX_PAGES) { "章节页数超出离线下载限制" }
        require(session.pages.all { it.pageNumber >= 0 }) { "章节页码无效" }
        val key = session.chapterKey
        val lock = CHAPTER_LOCKS[(key.hashCode() and Int.MAX_VALUE) % CHAPTER_LOCKS.size]
        lock.withLock {
            if (isDownloaded(session)) {
                val manifest = readManifest(File(root, key))!!
                return@withLock MangaOfflineDownloadReport(
                    pageCount = session.pages.size,
                    bytes = manifest["bytes"]?.toLongOrNull() ?: 0L,
                    alreadyDownloaded = true
                )
            }

            Files.createDirectories(root.toPath())
            val staging = File(root, ".$key.partial")
            if (staging.exists()) check(staging.deleteRecursively()) { "无法清理未完成的离线下载" }
            check(staging.mkdirs()) { "无法创建离线下载目录" }
            val completed = AtomicInteger(0)
            val totalBytes = AtomicLong(0)

            try {
                coroutineScope {
                    session.pages.map { page ->
                        async(Dispatchers.IO) {
                            DOWNLOAD_SLOTS.withPermit {
                                coroutineContext.ensureActive()
                                val bytes = session.engine.fetchImage(session.source, page)
                                coroutineContext.ensureActive()
                                require(bytes.size in 1..MAX_IMAGE_BYTES) { "图片大小无效或超过 20 MiB" }
                                val decoded = MangaImageDecoder.decode(bytes)
                                decoded.recycle()

                                val total = totalBytes.addAndGet(bytes.size.toLong())
                                require(total <= MAX_CHAPTER_BYTES) { "单章离线数据超过 512 MiB 上限" }

                                val target = File(staging, "${page.pageNumber}.img")
                                val temporary = File(staging, "${page.pageNumber}.part")
                                temporary.writeBytes(bytes)
                                coroutineContext.ensureActive()
                                Files.move(
                                    temporary.toPath(),
                                    target.toPath(),
                                    StandardCopyOption.REPLACE_EXISTING,
                                    StandardCopyOption.ATOMIC_MOVE
                                )
                                onProgress(completed.incrementAndGet(), session.pages.size, total)
                            }
                        }
                    }.awaitAll()
                }

                val pageNumbers = session.pages.joinToString(",") { it.pageNumber.toString() }
                val manifest = buildString {
                    appendLine("format=$FORMAT_VERSION")
                    appendLine("chapterKey=$key")
                    appendLine("pageCount=${session.pages.size}")
                    appendLine("bytes=${totalBytes.get()}")
                    appendLine("pages=$pageNumbers")
                    appendLine("sourceId=${encodeManifestValue(session.source.id)}")
                    appendLine("sourceName=${encodeManifestValue(session.source.name)}")
                    appendLine("sourceRevision=${encodeManifestValue(session.revision)}")
                    appendLine("bookKey=${encodeManifestValue(session.bookKey)}")
                    appendLine("bookTitle=${encodeManifestValue(session.bookTitle)}")
                    appendLine("chapterUrl=${encodeManifestValue(session.chapter.url)}")
                    appendLine("chapterTitle=${encodeManifestValue(session.chapter.title)}")
                    appendLine("downloadedAtEpochMs=${System.currentTimeMillis()}")
                }
                val manifestPart = File(staging, "manifest.part")
                manifestPart.writeText(manifest, Charsets.UTF_8)
                Files.move(
                    manifestPart.toPath(),
                    File(staging, "manifest.txt").toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE
                )

                // Persist the source page references too, so the chapter can be opened
                // again without asking the source engine to resolve its page list.
                val refs = session.pages.joinToString("\n") { page ->
                    val url = Base64.getUrlEncoder().withoutPadding().encodeToString(page.imageUrl.toByteArray(Charsets.UTF_8))
                    val referer = Base64.getUrlEncoder().withoutPadding().encodeToString((page.referer ?: "").toByteArray(Charsets.UTF_8))
                    "${page.pageNumber}\t$url\t$referer"
                }
                val refsPart = File(staging, "pages.part")
                refsPart.writeText(refs, Charsets.UTF_8)
                Files.move(
                    refsPart.toPath(),
                    File(staging, "pages.txt").toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE
                )

                STORAGE_LOCK.withLock {
                    val existingBytes = root.listFiles().orEmpty()
                        .asSequence()
                        .filter { it.isDirectory && it.name != key && !it.name.endsWith(".partial") }
                        .sumOf { directory ->
                            directory.listFiles().orEmpty()
                                .filter { it.isFile && it.extension == "img" }
                                .sumOf { it.length() }
                        }
                    require(existingBytes + totalBytes.get() <= MAX_TOTAL_BYTES) {
                        "离线章节总占用超过 2 GiB 上限，请先删除不需要的离线章节"
                    }
                    val destination = File(root, key)
                    if (destination.exists()) check(destination.deleteRecursively()) { "无法替换旧离线章节" }
                    Files.move(staging.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE)
                }
                MangaOfflineDownloadReport(session.pages.size, totalBytes.get(), alreadyDownloaded = false)
            } catch (error: Throwable) {
                staging.deleteRecursively()
                if (error is CancellationException) throw error
                throw error
            }
        }
    }

    suspend fun loadPageRefs(chapterKey: String): List<MangaPageRef>? = withContext(Dispatchers.IO) {
        if (!isDownloaded(chapterKey)) return@withContext null
        val file = File(File(root, chapterKey), "pages.txt")
        runCatching {
            file.readLines(Charsets.UTF_8).map { line ->
                val fields = line.split('\t')
                require(fields.size == 3)
                val number = fields[0].toInt()
                val url = String(Base64.getUrlDecoder().decode(fields[1]), Charsets.UTF_8)
                val referer = String(Base64.getUrlDecoder().decode(fields[2]), Charsets.UTF_8)
                    .takeIf { it.isNotBlank() }
                require(number >= 0 && url.isNotBlank())
                MangaPageRef(number, url, referer)
            }.also { refs ->
                require(refs.isNotEmpty() && refs.zipWithNext().all { (a, b) -> a.pageNumber < b.pageNumber })
                val manifest = readManifest(File(root, chapterKey))!!
                require(refs.map { it.pageNumber } == parsePageNumbers(manifest["pages"]))
            }
        }.getOrNull()
    }

    suspend fun readPage(session: MangaReaderSession, position: Int): ByteArray? = withContext(Dispatchers.IO) {
        if (position !in session.pages.indices) return@withContext null
        val directory = File(root, session.chapterKey)
        val manifest = readManifest(directory) ?: return@withContext null
        if (manifest["format"] != FORMAT_VERSION || manifest["chapterKey"] != session.chapterKey ||
            manifest["pageCount"]?.toIntOrNull() != session.pages.size ||
            parsePageNumbers(manifest["pages"]) != session.pages.map { it.pageNumber }) {
            return@withContext null
        }
        // Check only the requested image here; scanning all chapter files on every page
        // would make a long offline chapter increasingly expensive to read.
        val pageNumber = session.pages[position].pageNumber
        val file = File(directory, "$pageNumber.img")
        runCatching { file.takeIf { it.isFile && it.length() in 1..MAX_IMAGE_BYTES.toLong() }?.readBytes() }
            .getOrNull()
    }

    /** Invalidate only the damaged page, preserving all other downloaded pages.
     * The chapter lock and byte comparison avoid removing a newly downloaded replacement.
     */
    internal suspend fun invalidateCorruptPage(
        session: MangaReaderSession,
        position: Int,
        observedBytes: ByteArray,
    ) = withContext(Dispatchers.IO) {
        if (position !in session.pages.indices) return@withContext
        val key = session.chapterKey
        val lock = CHAPTER_LOCKS[(key.hashCode() and Int.MAX_VALUE) % CHAPTER_LOCKS.size]
        lock.withLock {
            val file = File(File(root, key), "${session.pages[position].pageNumber}.img")
            if (file.isFile && file.length() == observedBytes.size.toLong()) {
                val unchanged = runCatching { file.readBytes().contentEquals(observedBytes) }
                    .getOrDefault(false)
                if (unchanged) file.delete()
            }
        }
    }

    suspend fun delete(chapterKey: String): Boolean = withContext(Dispatchers.IO) {
        if (!chapterKey.matches(Regex("[a-f0-9]{64}"))) return@withContext false
        val lock = CHAPTER_LOCKS[(chapterKey.hashCode() and Int.MAX_VALUE) % CHAPTER_LOCKS.size]
        lock.withLock {
            val directory = File(root, chapterKey)
            if (!directory.exists()) false else directory.deleteRecursively()
        }
    }

    private fun encodeManifestValue(value: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(value.toByteArray(Charsets.UTF_8))

    private fun decodeManifestValue(value: String?): String {
        if (value.isNullOrBlank()) return ""
        return runCatching {
            String(Base64.getUrlDecoder().decode(value), Charsets.UTF_8)
        }.getOrDefault("")
    }

    private fun readManifest(directory: File): Map<String, String>? = runCatching {
        val file = File(directory, "manifest.txt")
        if (!file.isFile || file.length() !in 1..64 * 1024) return null
        file.readLines(Charsets.UTF_8).mapNotNull { line ->
            val split = line.indexOf('=')
            if (split <= 0) null else line.substring(0, split) to line.substring(split + 1)
        }.toMap()
    }.getOrNull()

    private fun parsePageNumbers(raw: String?): List<Int>? {
        if (raw.isNullOrBlank()) return null
        val values = raw.split(',').map { it.toIntOrNull() ?: return null }
        if (values.any { it < 0 } || values.distinct().size != values.size) return null
        return values
    }

    companion object {
        private val CHAPTER_LOCKS = Array(CHAPTER_LOCK_STRIPES) { Mutex() }
        private val STORAGE_LOCK = Mutex()
        private val DOWNLOAD_SLOTS = Semaphore(MAX_PARALLEL_DOWNLOADS)
        private const val FORMAT_VERSION = "1"
        private const val MAX_PAGES = 2000
        private const val MAX_PAGE_REFS_BYTES = 32 * 1024 * 1024
        private const val MAX_TOTAL_BYTES = 2L * 1024 * 1024 * 1024
        private const val MAX_IMAGE_BYTES = 20 * 1024 * 1024
        private const val MAX_CHAPTER_BYTES = 512L * 1024 * 1024
        private const val MAX_PARALLEL_DOWNLOADS = 2
        private const val CHAPTER_LOCK_STRIPES = 64
    }
}
