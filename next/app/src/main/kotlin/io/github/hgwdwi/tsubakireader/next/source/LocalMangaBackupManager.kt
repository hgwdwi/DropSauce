package io.github.hgwdwi.tsubakireader.next.source

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
private data class LocalMangaBackupFile(
    val path: String,
    val sizeBytes: Long,
    val sha256: String
)

@Serializable
private data class LocalMangaBackupBook(
    val manifest: LocalMangaManifest,
    val files: List<LocalMangaBackupFile>
)

@Serializable
private data class LocalMangaBackupPayload(
    val schema: String,
    val schemaVersion: Int,
    val createdAtEpochMs: Long,
    val books: List<LocalMangaBackupBook>
)

@Serializable
private data class LocalMangaBackupEnvelope(
    val format: String,
    val formatVersion: Int,
    val payload: LocalMangaBackupPayload,
    val sha256: String
)

@Serializable
private data class LocalMangaBackupFooter(
    val marker: String,
    val headerSha256: String,
    val fileCount: Int,
    val totalBytes: Long
)

private data class LocalMangaBackupPreparedBook(
    val record: LocalMangaBackupBook,
    val sourceFiles: List<Pair<String, File>>
)

private data class LocalMangaBackupDigest(
    val sizeBytes: Long,
    val sha256: String
)

private class NonClosingOutputStream(output: OutputStream) : FilterOutputStream(output) {
    override fun close() {
        flush()
    }
}

data class LocalMangaBackupExportReport(
    val books: Int,
    val pages: Int,
    val files: Int,
    val bytes: Long
)

data class LocalMangaBackupRestoreReport(
    val booksImported: Int,
    val booksSkipped: Int,
    val pagesImported: Int,
    val filesImported: Int,
    val bytesImported: Long,
    val filesVerified: Int
)

/**
 * Streaming ZIP backup for imported local manga payloads.
 *
 * The archive starts with a checksummed metadata envelope, contains only generated
 * app-owned payload paths, and ends with a completion record. Import stages and
 * validates every file before committing any book into the visible library.
 */
object LocalMangaBackupManager {
    private const val FORMAT = "tsubaki-local-manga-content-backup"
    private const val VERSION = 1
    private const val HEADER_ENTRY = "backup-manifest.json"
    private const val FOOTER_ENTRY = "backup-complete.json"
    private const val FOOTER_MARKER = "TSUBAKI_LOCAL_MANGA_BACKUP_COMPLETE_V1"
    private const val MAX_HEADER_BYTES = 64L * 1024 * 1024
    private const val MAX_FOOTER_BYTES = 64L * 1024
    private const val MAX_BOOKS = 2_000
    private const val MAX_FILES = 100_000
    private const val MAX_TOTAL_BACKUP_BYTES = 8L * 1024 * 1024 * 1024

    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = false
    }

    /** Writes a complete backup without closing the caller-owned output stream. */
    fun export(
        repository: LocalMangaImportRepository,
        output: OutputStream
    ): LocalMangaBackupExportReport {
        val books = repository.list()
        require(books.size <= MAX_BOOKS) { "本地漫画数量超过 $MAX_BOOKS 本备份上限" }

        var totalBytes = 0L
        var totalFiles = 0
        var totalPages = 0
        val prepared = books.map { book ->
            val sourceFiles = repository.backupPayloadFiles(book)
            val metadata = sourceFiles.map { (relativePath, file) ->
                val digest = digestFile(file, fileLimit(book.manifest, relativePath))
                totalBytes = checkedAdd(totalBytes, digest.sizeBytes, MAX_TOTAL_BACKUP_BYTES)
                totalFiles++
                require(totalFiles <= MAX_FILES) { "本地漫画文件条目超过 $MAX_FILES 项备份上限" }
                LocalMangaBackupFile(relativePath, digest.sizeBytes, digest.sha256)
            }
            totalPages += book.pageCount
            LocalMangaBackupPreparedBook(
                LocalMangaBackupBook(book.manifest, metadata),
                sourceFiles
            )
        }

        val payload = LocalMangaBackupPayload(
            schema = FORMAT,
            schemaVersion = VERSION,
            createdAtEpochMs = System.currentTimeMillis(),
            books = prepared.map { it.record }
        )
        validatePayload(payload, repository)
        val payloadBytes = json.encodeToString(payload).encodeToByteArray()
        val envelope = LocalMangaBackupEnvelope(FORMAT, VERSION, payload, sha256(payloadBytes))
        val headerBytes = json.encodeToString(envelope).encodeToByteArray()
        require(headerBytes.size.toLong() <= MAX_HEADER_BYTES) { "备份清单超过 64 MiB 限制" }
        val headerDigest = sha256(headerBytes)

        val zip = ZipOutputStream(NonClosingOutputStream(output))
        zip.setLevel(Deflater.BEST_SPEED)
        zip.putNextEntry(ZipEntry(HEADER_ENTRY))
        zip.write(headerBytes)
        zip.closeEntry()

        var writtenFiles = 0
        prepared.forEach { item ->
            item.sourceFiles.forEachIndexed { index, (relativePath, file) ->
                val metadata = item.record.files[index]
                zip.putNextEntry(ZipEntry(zipPath(item.record.manifest.id, relativePath)))
                val copied = copyFileAndDigest(file, zip, fileLimit(item.record.manifest, relativePath))
                require(copied == LocalMangaBackupDigest(metadata.sizeBytes, metadata.sha256)) {
                    "导出期间本地漫画文件发生变化：${item.record.manifest.title}/$relativePath"
                }
                zip.closeEntry()
                writtenFiles++
            }
        }

        val footer = LocalMangaBackupFooter(
            marker = FOOTER_MARKER,
            headerSha256 = headerDigest,
            fileCount = writtenFiles,
            totalBytes = totalBytes
        )
        zip.putNextEntry(ZipEntry(FOOTER_ENTRY))
        zip.write(json.encodeToString(footer).encodeToByteArray())
        zip.closeEntry()
        zip.finish()
        zip.close()

        return LocalMangaBackupExportReport(books.size, totalPages, writtenFiles, totalBytes)
    }

    /**
     * Restores transactionally. Existing identical books are skipped; conflicts,
     * unsafe paths, missing files, hash mismatches, and incomplete archives fail
     * before any staged book is made visible.
     */
    fun restore(
        repository: LocalMangaImportRepository,
        input: InputStream
    ): LocalMangaBackupRestoreReport {
        val stagingRoot = repository.createBackupRestoreStagingRoot()
        val committedIds = mutableListOf<String>()
        try {
            val zip = ZipInputStream(input)
            val first = zip.nextEntry ?: error("本地漫画备份为空")
            require(!first.isDirectory && first.name == HEADER_ENTRY) {
                "本地漫画备份缺少首部清单"
            }
            val headerBytes = readCurrentEntry(zip, MAX_HEADER_BYTES)
            zip.closeEntry()

            val envelope = json.decodeFromString<LocalMangaBackupEnvelope>(headerBytes.decodeToString())
            require(envelope.format == FORMAT && envelope.formatVersion == VERSION) {
                "本地漫画备份格式或版本不受支持"
            }
            val payloadBytes = json.encodeToString(envelope.payload).encodeToByteArray()
            require(sha256(payloadBytes).equals(envelope.sha256, ignoreCase = true)) {
                "本地漫画备份清单 SHA-256 校验失败"
            }
            val expectedTotalBytes = validatePayload(envelope.payload, repository)

            data class ExpectedFile(
                val book: LocalMangaBackupBook,
                val file: LocalMangaBackupFile
            )
            val expected = linkedMapOf<String, ExpectedFile>()
            envelope.payload.books.forEach { book ->
                book.files.forEach { file ->
                    val name = zipPath(book.manifest.id, file.path)
                    require(expected.put(name, ExpectedFile(book, file)) == null) {
                        "备份清单包含重复文件路径：$name"
                    }
                }
            }

            val seen = HashSet<String>()
            var actualTotalBytes = 0L
            var footer: LocalMangaBackupFooter? = null
            while (true) {
                val entry = zip.nextEntry ?: break
                require(!entry.isDirectory) { "备份中不允许目录条目：${entry.name}" }
                if (entry.name == FOOTER_ENTRY) {
                    require(footer == null) { "备份包含重复完成标记" }
                    val footerBytes = readCurrentEntry(zip, MAX_FOOTER_BYTES)
                    zip.closeEntry()
                    footer = json.decodeFromString<LocalMangaBackupFooter>(footerBytes.decodeToString())
                    require(zip.nextEntry() == null) { "完成标记之后仍有多余 ZIP 条目" }
                    break
                }

                val expectedFile = expected[entry.name]
                    ?: error("备份包含未声明或不安全的 ZIP 条目：${entry.name}")
                require(seen.add(entry.name)) { "备份包含重复文件：${entry.name}" }

                val id = expectedFile.book.manifest.id
                val bookDirectory = File(stagingRoot, id).canonicalFile
                require(bookDirectory.path.startsWith(stagingRoot.canonicalFile.path + File.separator)) {
                    "恢复目录越界"
                }
                val target = File(bookDirectory, expectedFile.file.path).canonicalFile
                require(target.path.startsWith(bookDirectory.path + File.separator)) {
                    "恢复文件路径越界：${expectedFile.file.path}"
                }

                val limit = fileLimit(expectedFile.book.manifest, expectedFile.file.path)
                val copied = copyCurrentEntry(
                    zip,
                    target,
                    limit,
                    MAX_TOTAL_BACKUP_BYTES - actualTotalBytes
                )
                zip.closeEntry()
                require(copied.sizeBytes == expectedFile.file.sizeBytes &&
                    copied.sha256.equals(expectedFile.file.sha256, ignoreCase = true)) {
                    "漫画文件校验失败：${entry.name}"
                }
                actualTotalBytes = checkedAdd(actualTotalBytes, copied.sizeBytes, MAX_TOTAL_BACKUP_BYTES)
            }

            val completed = footer ?: error("备份缺少完成标记，文件可能不完整")
            require(seen.size == expected.size) {
                "备份文件不完整：期望 ${expected.size} 个文件，实际 ${seen.size} 个"
            }
            require(completed.marker == FOOTER_MARKER &&
                completed.headerSha256.equals(sha256(headerBytes), ignoreCase = true) &&
                completed.fileCount == expected.size &&
                completed.totalBytes == actualTotalBytes &&
                actualTotalBytes == expectedTotalBytes) {
                "本地漫画备份完成标记或总量校验失败"
            }

            envelope.payload.books.forEach { record ->
                repository.validateRestoredBook(File(stagingRoot, record.manifest.id), record.manifest)
            }

            val toImport = mutableListOf<LocalMangaBackupBook>()
            var skipped = 0
            envelope.payload.books.forEach { record ->
                val id = record.manifest.id
                val existing = repository.findBookById(id)
                if (existing == null) {
                    require(!repository.bookDirectoryExists(id)) {
                        "本地漫画目录已存在但清单无效，拒绝覆盖：$id"
                    }
                    toImport += record
                } else {
                    require(sameContentIdentity(existing.manifest, record.manifest)) {
                        "本地漫画 ID 冲突，现有内容与备份不一致：${record.manifest.title}"
                    }
                    val existingFiles = repository.backupPayloadFiles(existing)
                    require(existingFiles.size == record.files.size) { "现有漫画文件数量与备份不一致" }
                    existingFiles.forEachIndexed { index, (path, file) ->
                        val metadata = record.files[index]
                        require(path == metadata.path)
                        val digest = digestFile(file, fileLimit(record.manifest, path))
                        require(digest.sizeBytes == metadata.sizeBytes &&
                            digest.sha256.equals(metadata.sha256, ignoreCase = true)) {
                            "现有漫画文件与备份内容不一致：${record.manifest.title}/$path"
                        }
                    }
                    skipped++
                }
            }

            var pagesImported = 0
            var filesImported = 0
            var bytesImported = 0L
            toImport.forEach { record ->
                val id = record.manifest.id
                repository.commitRestoredBook(File(stagingRoot, id), record.manifest)
                committedIds += id
                pagesImported += record.manifest.pageEntries.size
                filesImported += record.files.size
                bytesImported = checkedAdd(
                    bytesImported,
                    record.files.sumOf { it.sizeBytes },
                    MAX_TOTAL_BACKUP_BYTES
                )
            }

            return LocalMangaBackupRestoreReport(
                booksImported = committedIds.size,
                booksSkipped = skipped,
                pagesImported = pagesImported,
                filesImported = filesImported,
                bytesImported = bytesImported,
                filesVerified = seen.size
            )
        } catch (error: Throwable) {
            committedIds.asReversed().forEach { id ->
                runCatching { repository.delete(id) }
            }
            throw error
        } finally {
            stagingRoot.deleteRecursively()
        }
    }

    private fun validatePayload(
        payload: LocalMangaBackupPayload,
        repository: LocalMangaImportRepository
    ): Long {
        require(payload.schema == FORMAT && payload.schemaVersion == VERSION) {
            "本地漫画备份清单格式或版本无效"
        }
        require(payload.createdAtEpochMs > 0) { "本地漫画备份时间戳无效" }
        require(payload.books.size <= MAX_BOOKS) { "备份漫画数量超过 $MAX_BOOKS 本限制" }

        val ids = HashSet<String>()
        val paths = HashSet<String>()
        var totalBytes = 0L
        var totalFiles = 0

        payload.books.forEach { book ->
            val manifest = book.manifest
            repository.validateBackupManifest(manifest)
            require(ids.add(manifest.id)) { "备份包含重复漫画 ID：${manifest.id}" }
            val expectedPaths = if (manifest.kind == "PDF") {
                listOf(manifest.documentFile ?: error("PDF 缺少文档文件"))
            } else {
                manifest.pageEntries
            }
            require(book.files.map { it.path } == expectedPaths) {
                "备份文件清单与漫画页清单不一致：${manifest.title}"
            }

            var bookBytes = 0L
            book.files.forEach { file ->
                val limit = fileLimit(manifest, file.path)
                require(file.sizeBytes in 1L..limit) { "备份文件大小无效：${manifest.title}/${file.path}" }
                require(file.sha256.matches(Regex("[0-9a-f]{64}"))) {
                    "备份文件 SHA-256 格式无效：${manifest.title}/${file.path}"
                }
                val entryName = zipPath(manifest.id, file.path)
                require(paths.add(entryName)) { "备份包含重复文件路径：$entryName" }
                bookBytes = checkedAdd(bookBytes, file.sizeBytes, LocalMangaImportRepository.MAX_TOTAL_IMAGE_BYTES)
                totalBytes = checkedAdd(totalBytes, file.sizeBytes, MAX_TOTAL_BACKUP_BYTES)
                totalFiles++
                require(totalFiles <= MAX_FILES) { "备份文件条目超过 $MAX_FILES 项限制" }
            }
        }
        return totalBytes
    }

    private fun sameContentIdentity(
        existing: LocalMangaManifest,
        incoming: LocalMangaManifest
    ): Boolean =
        existing.id == incoming.id &&
            existing.sha256 == incoming.sha256 &&
            existing.kind == incoming.kind &&
            existing.sizeBytes == incoming.sizeBytes &&
            existing.pageEntries == incoming.pageEntries &&
            existing.documentFile == incoming.documentFile

    private fun fileLimit(manifest: LocalMangaManifest, path: String): Long =
        if (manifest.kind == "PDF" && path == manifest.documentFile) {
            LocalMangaImportRepository.MAX_ARCHIVE_BYTES
        } else {
            LocalMangaImportRepository.MAX_PAGE_BYTES.toLong()
        }

    private fun zipPath(id: String, relativePath: String): String = "books/$id/$relativePath"

    private fun checkedAdd(current: Long, value: Long, limit: Long): Long {
        require(value >= 0 && current <= limit - value) { "本地漫画备份总量超过允许上限" }
        return current + value
    }

    private fun readCurrentEntry(zip: ZipInputStream, limit: Long): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(32 * 1024)
        var total = 0L
        while (true) {
            val count = zip.read(buffer)
            if (count < 0) break
            total = checkedAdd(total, count.toLong(), limit)
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun copyCurrentEntry(
        zip: ZipInputStream,
        target: File,
        fileLimit: Long,
        remainingTotal: Long
    ): LocalMangaBackupDigest {
        target.parentFile?.let { check(it.isDirectory || it.mkdirs()) { "无法创建漫画恢复目录" } }
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        FileOutputStream(target).use { output ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = zip.read(buffer)
                if (count < 0) break
                total = checkedAdd(total, count.toLong(), minOf(fileLimit, remainingTotal))
                digest.update(buffer, 0, count)
                output.write(buffer, 0, count)
            }
        }
        require(total > 0) { "备份包含空漫画文件" }
        return LocalMangaBackupDigest(total, digest.digest().toHex())
    }

    private fun digestFile(file: File, limit: Long): LocalMangaBackupDigest =
        copyFileAndDigest(file, null, limit)

    private fun copyFileAndDigest(
        file: File,
        output: OutputStream?,
        limit: Long
    ): LocalMangaBackupDigest {
        require(file.isFile && file.length() in 1L..limit) { "本地漫画文件缺失或大小无效：${file.name}" }
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total = checkedAdd(total, count.toLong(), limit)
                digest.update(buffer, 0, count)
                output?.write(buffer, 0, count)
            }
        }
        return LocalMangaBackupDigest(total, digest.digest().toHex())
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

    private fun ByteArray.toHex(): String =
        joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
}
