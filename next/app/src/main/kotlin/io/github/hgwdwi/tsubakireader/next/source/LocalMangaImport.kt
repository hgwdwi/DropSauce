package io.github.hgwdwi.tsubakireader.next.source

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.github.junrar.Archive
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipFile
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

@Serializable
data class LocalMangaManifest(
    val id: String,
    val title: String,
    val kind: String,
    val originalName: String,
    val sha256: String,
    val sizeBytes: Long,
    val pageEntries: List<String>,
    val importedAtEpochMs: Long,
    val documentFile: String? = null
)

data class LocalMangaBook(
    val manifest: LocalMangaManifest,
    val directory: File
) {
    val id: String get() = manifest.id
    val title: String get() = manifest.title
    val kind: String get() = manifest.kind
    val pageCount: Int get() = manifest.pageEntries.size
    val sourceId: String get() = "local-manga:" + manifest.id
    val detailUrl: String get() = "local-manga://" + manifest.id

    fun descriptor() = SourceDescriptor(
        id = sourceId,
        name = title,
        baseUrl = detailUrl + "/",
        rawConfiguration = "",
        enabled = true
    )
}

/**
 * Imports local manga into app-private storage. Archive paths are never used as output paths:
 * every accepted image is written to a generated page filename after bounded streaming.
 */
class LocalMangaImportRepository(private val root: File) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    constructor(context: Context) : this(File(context.filesDir, "local-manga-v1"))

    fun list(): List<LocalMangaBook> {
        if (!root.isDirectory) return emptyList()
        return root.listFiles().orEmpty()
            .filter { it.isDirectory && it.name.matches(Regex("[0-9a-f]{24}")) }
            .mapNotNull { directory ->
                runCatching {
                    val manifestFile = File(directory, MANIFEST_NAME)
                    require(manifestFile.isFile && manifestFile.length() in 1L..MAX_MANIFEST_BYTES.toLong())
                    val manifest = json.decodeFromString<LocalMangaManifest>(manifestFile.readText(Charsets.UTF_8))
                    require(manifest.id == directory.name)
                    validateManifest(directory, manifest)
                    LocalMangaBook(manifest, directory)
                }.getOrNull()
            }
            .sortedByDescending { it.manifest.importedAtEpochMs }
    }

    fun importArchive(uri: Uri, resolver: ContentResolver): LocalMangaBook {
        ensureRoot()
        val displayName = displayName(uri, resolver)
        val upload = File(root, ".upload-" + UUID.randomUUID().toString())
        try {
            resolver.openInputStream(uri)?.use { input ->
                copyBounded(input, upload, MAX_ARCHIVE_BYTES)
            } ?: error("无法读取所选文件")
            return importArchiveFile(upload, displayName)
        } finally {
            upload.delete()
        }
    }

    /** Testable file entry point; the source file is not modified. */
    fun importArchiveFile(sourceFile: File, displayName: String = sourceFile.name): LocalMangaBook {
        ensureRoot()
        require(sourceFile.isFile && sourceFile.length() in 1L..MAX_ARCHIVE_BYTES) {
            "文件为空或超过 512 MiB 导入上限"
        }
        val kind = detectKind(sourceFile, displayName)
        val sha = sha256(sourceFile)
        val id = sha.take(24)
        list().firstOrNull { it.id == id }?.let { return it }

        val staging = File(root, ".import-" + UUID.randomUUID().toString())
        check(staging.mkdirs()) { "无法创建本地漫画导入目录" }
        try {
            val entries = when (kind) {
                "CBZ", "ZIP" -> extractZip(sourceFile, staging)
                "CBR" -> extractRar(sourceFile, staging)
                "PDF" -> {
                    val target = File(staging, PDF_FILE_NAME)
                    sourceFile.copyTo(target, overwrite = false)
                    val count = pdfPageCount(target)
                    require(count in 1..MAX_PAGES) { "PDF 页数必须在 1–$MAX_PAGES 之间" }
                    (0 until count).map { "pdf:$it" }
                }
                else -> error("不支持的本地漫画格式")
            }
            require(entries.isNotEmpty()) { "文件中没有可识别的漫画图片页" }
            val manifest = LocalMangaManifest(
                id = id,
                title = titleFromName(displayName),
                kind = kind,
                originalName = displayName.take(240),
                sha256 = sha,
                sizeBytes = sourceFile.length(),
                pageEntries = entries,
                importedAtEpochMs = System.currentTimeMillis(),
                documentFile = if (kind == "PDF") PDF_FILE_NAME else null
            )
            return commit(staging, manifest)
        } catch (error: Throwable) {
            staging.deleteRecursively()
            throw error
        }
    }

    fun importImageTree(treeUri: Uri, resolver: ContentResolver, context: Context): LocalMangaBook {
        ensureRoot()
        val tree = DocumentFile.fromTreeUri(context, treeUri)
            ?: error("无法读取所选图片目录")
        require(tree.isDirectory) { "所选位置不是目录" }

        val candidates = mutableListOf<Pair<String, DocumentFile>>()
        val visitedEntries = intArrayOf(0)
        collectImages(tree, "", 0, candidates, visitedEntries)
        val ordered = candidates.sortedBy { naturalSortKey(it.first) }
        require(ordered.isNotEmpty()) { "目录中没有支持的图片文件" }
        require(ordered.size <= MAX_PAGES) { "图片数量超过 $MAX_PAGES 页上限" }

        val staging = File(root, ".import-" + UUID.randomUUID().toString())
        check(staging.mkdirs()) { "无法创建本地漫画导入目录" }
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val pageEntries = mutableListOf<String>()
            var total = 0L
            ordered.forEachIndexed { index, item ->
                digest.update(item.first.encodeToByteArray())
                val ext = extension(item.first)
                val relative = pageRelativePath(index, ext)
                val target = safeChild(staging, relative)
                val input = resolver.openInputStream(item.second.uri)
                    ?: error("无法读取图片：" + item.first)
                val copied = input.use { copyBounded(it, target, MAX_PAGE_BYTES.toLong()) }
                total += copied
                require(total <= MAX_TOTAL_IMAGE_BYTES) { "图片目录解压总量超过 1 GiB 上限" }
                digest.update(target.readBytes())
                pageEntries += relative
            }
            val sha = digest.digest().toHex()
            val id = sha.take(24)
            list().firstOrNull { it.id == id }?.let {
                staging.deleteRecursively()
                return it
            }
            val manifest = LocalMangaManifest(
                id = id,
                title = titleFromName(tree.name ?: "本地图片漫画"),
                kind = "IMAGE_FOLDER",
                originalName = (tree.name ?: "图片目录").take(240),
                sha256 = sha,
                sizeBytes = total,
                pageEntries = pageEntries,
                importedAtEpochMs = System.currentTimeMillis()
            )
            return commit(staging, manifest)
        } catch (error: Throwable) {
            staging.deleteRecursively()
            throw error
        }
    }

    fun delete(id: String) {
        require(id.matches(Regex("[0-9a-f]{24}"))) { "本地漫画 ID 无效" }
        val target = File(root, id).canonicalFile
        require(target.parentFile == root.canonicalFile) { "拒绝删除目录外的文件" }
        if (target.exists()) check(target.deleteRecursively()) { "删除本地漫画失败" }
    }

    fun fetchPage(book: LocalMangaBook, pageIndex: Int): ByteArray {
        require(pageIndex in book.manifest.pageEntries.indices) { "页码超出范围" }
        val entry = book.manifest.pageEntries[pageIndex]
        if (entry.startsWith("pdf:")) {
            val pdf = safeChild(book.directory, book.manifest.documentFile ?: PDF_FILE_NAME)
            return renderPdfPage(pdf, entry.substringAfter(':').toInt())
        }
        val pageFile = safeChild(book.directory, entry)
        require(pageFile.isFile && pageFile.length() in 1L..MAX_PAGE_BYTES.toLong()) {
            "本地图片文件缺失或大小无效"
        }
        return pageFile.readBytes()
    }

    private fun extractZip(source: File, staging: File): List<String> {
        val pages = mutableListOf<String>()
        var total = 0L
        ZipFile(source).use { zip ->
            val candidates = mutableListOf<java.util.zip.ZipEntry>()
            val enumeration = zip.entries()
            var entriesSeen = 0
            while (enumeration.hasMoreElements()) {
                entriesSeen++
                require(entriesSeen <= MAX_ARCHIVE_ENTRIES) {
                    "压缩包条目数量超过 $MAX_ARCHIVE_ENTRIES 项上限"
                }
                val entry = enumeration.nextElement()
                if (!entry.isDirectory && isImageName(entry.name)) candidates += entry
                require(candidates.size <= MAX_PAGES) { "压缩包图片数量超过 $MAX_PAGES 页上限" }
            }
            candidates.sortBy { naturalSortKey(it.name) }
            candidates.forEach { entry ->
                if (entry.size > MAX_PAGE_BYTES.toLong()) error("单张图片超过 20 MiB：" + entry.name)
                val target = safeChild(staging, pageRelativePath(pages.size, extension(entry.name)))
                val size = zip.getInputStream(entry).use { copyBounded(it, target, MAX_PAGE_BYTES.toLong()) }
                total += size
                require(total <= MAX_TOTAL_IMAGE_BYTES) { "压缩包解压总量超过 1 GiB 上限" }
                pages += target.relativeTo(staging).invariantSeparatorsPath
            }
        }
        return pages
    }

    private fun extractRar(source: File, staging: File): List<String> {
        val pages = mutableListOf<String>()
        var total = 0L
        Archive(source).use { archive ->
            val headers = archive.fileHeaders
            require(headers.size <= MAX_ARCHIVE_ENTRIES) {
                "RAR 条目数量超过 $MAX_ARCHIVE_ENTRIES 项上限"
            }
            val candidates = headers
                .filter { !it.isDirectory && isImageName(it.fileName) }
                .sortedBy { naturalSortKey(it.fileName) }
            require(candidates.size <= MAX_PAGES) { "RAR 图片数量超过 $MAX_PAGES 页上限" }
            candidates.forEach { header ->
                require(header.fullUnpackSize in 1L..MAX_PAGE_BYTES.toLong()) {
                    "RAR 图片声明大小无效或超过 20 MiB：" + header.fileName
                }
                val target = safeChild(staging, pageRelativePath(pages.size, extension(header.fileName)))
                val size = archive.getInputStream(header).use { copyBounded(it, target, MAX_PAGE_BYTES.toLong()) }
                total += size
                require(total <= MAX_TOTAL_IMAGE_BYTES) { "RAR 解压总量超过 1 GiB 上限" }
                pages += target.relativeTo(staging).invariantSeparatorsPath
            }
        }
        return pages
    }

    private fun collectImages(
        directory: DocumentFile,
        prefix: String,
        depth: Int,
        output: MutableList<Pair<String, DocumentFile>>,
        visitedEntries: IntArray
    ) {
        require(depth <= MAX_DIRECTORY_DEPTH) { "图片目录层级超过 $MAX_DIRECTORY_DEPTH 层" }
        val children = directory.listFiles()
        require(children.size <= MAX_DIRECTORY_ITEMS) { "单个目录中的条目数量过多" }
        children.sortedBy { naturalSortKey(it.name ?: "") }.forEach { child ->
            visitedEntries[0]++
            require(visitedEntries[0] <= MAX_DIRECTORY_ITEMS) { "图片目录总条目数量超过 $MAX_DIRECTORY_ITEMS 项上限" }
            val name = child.name ?: return@forEach
            val relative = if (prefix.isBlank()) name else "$prefix/$name"
            when {
                child.isDirectory -> collectImages(child, relative, depth + 1, output, visitedEntries)
                child.isFile && isImageName(name) -> output += relative to child
            }
        }
    }

    private fun commit(staging: File, manifest: LocalMangaManifest): LocalMangaBook {
        validateManifest(staging, manifest)
        val manifestFile = File(staging, MANIFEST_NAME)
        manifestFile.writeText(json.encodeToString(manifest), Charsets.UTF_8)
        val target = File(root, manifest.id)
        if (target.exists()) {
            staging.deleteRecursively()
            return list().firstOrNull { it.id == manifest.id }
                ?: error("本地漫画记录已存在但无法读取")
        }
        check(staging.renameTo(target)) { "无法完成本地漫画导入提交" }
        return LocalMangaBook(manifest, target)
    }

    internal fun backupPayloadFiles(book: LocalMangaBook): List<Pair<String, File>> {
        val current = findBookById(book.id) ?: error("本地漫画已不存在：${book.id}")
        require(current.manifest == book.manifest) { "本地漫画清单已变化：${book.title}" }
        val paths = if (current.kind == "PDF") {
            listOf(current.manifest.documentFile ?: error("PDF 文档文件缺失"))
        } else {
            current.manifest.pageEntries
        }
        return paths.map { relative ->
            val file = safeChild(current.directory, relative)
            val limit = if (current.kind == "PDF") MAX_ARCHIVE_BYTES else MAX_PAGE_BYTES.toLong()
            require(file.isFile && file.length() in 1L..limit) {
                "本地漫画备份文件缺失或大小无效：$relative"
            }
            relative to file
        }
    }

    internal fun createBackupRestoreStagingRoot(): File {
        ensureRoot()
        val staging = File(root, ".restore-" + UUID.randomUUID().toString())
        check(staging.mkdirs()) { "无法创建本地漫画恢复暂存目录" }
        return staging
    }

    internal fun findBookById(id: String): LocalMangaBook? {
        require(id.matches(Regex("[0-9a-f]{24}"))) { "本地漫画 ID 无效" }
        return list().firstOrNull { it.id == id }
    }

    internal fun bookDirectoryExists(id: String): Boolean {
        require(id.matches(Regex("[0-9a-f]{24}"))) { "本地漫画 ID 无效" }
        return File(root, id).exists()
    }

    internal fun validateBackupManifest(manifest: LocalMangaManifest) {
        require(manifest.id.matches(Regex("[0-9a-f]{24}"))) { "本地漫画 ID 格式无效" }
        require(manifest.sha256.matches(Regex("[0-9a-f]{64}")) && manifest.id == manifest.sha256.take(24)) {
            "本地漫画 SHA-256 或 ID 无效"
        }
        require(manifest.title.isNotBlank() && manifest.title.length <= 120) { "本地漫画标题无效" }
        require(manifest.originalName.isNotBlank() && manifest.originalName.length <= 240) {
            "本地漫画原始文件名无效"
        }
        require(manifest.importedAtEpochMs > 0) { "本地漫画导入时间无效" }
        require(manifest.kind in setOf("CBZ", "ZIP", "CBR", "PDF", "IMAGE_FOLDER")) {
            "本地漫画格式不受支持"
        }
        val maximumSourceBytes = if (manifest.kind == "IMAGE_FOLDER") {
            MAX_TOTAL_IMAGE_BYTES
        } else {
            MAX_ARCHIVE_BYTES
        }
        require(manifest.sizeBytes in 1L..maximumSourceBytes) { "本地漫画原始大小无效" }
        require(manifest.pageEntries.isNotEmpty() && manifest.pageEntries.size <= MAX_PAGES) {
            "本地漫画页数无效"
        }
        require(manifest.pageEntries.distinct().size == manifest.pageEntries.size) {
            "本地漫画页路径重复"
        }

        if (manifest.kind == "PDF") {
            require(manifest.documentFile == PDF_FILE_NAME) { "PDF 文档文件名无效" }
            require(manifest.pageEntries.indices.all { manifest.pageEntries[it] == "pdf:$it" }) {
                "PDF 页面索引无效"
            }
        } else {
            require(manifest.documentFile == null) { "非 PDF 漫画不应包含文档文件" }
            manifest.pageEntries.forEachIndexed { index, entry ->
                val prefix = "pages/page-" + index.toString().padStart(4, '0') + "."
                require(entry.startsWith(prefix) && extension(entry) in IMAGE_EXTENSIONS) {
                    "本地漫画页路径无效：$entry"
                }
            }
        }
    }

    internal fun validateRestoredBook(directory: File, manifest: LocalMangaManifest) {
        require(directory.isDirectory) { "恢复漫画目录缺失：${manifest.title}" }
        validateManifest(directory, manifest)
    }

    internal fun commitRestoredBook(directory: File, manifest: LocalMangaManifest): LocalMangaBook {
        ensureRoot()
        validateRestoredBook(directory, manifest)
        val rootCanonical = root.canonicalFile
        val staged = directory.canonicalFile
        require(directory.name == manifest.id &&
            staged.path.startsWith(rootCanonical.path + File.separator)) {
            "拒绝提交应用私有目录之外的漫画恢复文件"
        }
        val target = File(root, manifest.id).canonicalFile
        require(target.parentFile == rootCanonical && !target.exists()) {
            "本地漫画目标目录已存在，拒绝覆盖"
        }
        File(staged, MANIFEST_NAME).writeText(json.encodeToString(manifest), Charsets.UTF_8)
        check(staged.renameTo(target)) { "无法提交恢复的本地漫画" }
        return LocalMangaBook(manifest, target)
    }

    private fun validateManifest(directory: File, manifest: LocalMangaManifest) {
        validateBackupManifest(manifest)
        if (manifest.kind == "PDF") {
            val document = safeChild(directory, PDF_FILE_NAME)
            require(document.isFile && document.length() in 1L..MAX_ARCHIVE_BYTES)
            require(document.length() == manifest.sizeBytes) { "PDF 文件大小与清单不一致" }
        } else {
            var totalBytes = 0L
            manifest.pageEntries.forEach { entry ->
                val page = safeChild(directory, entry)
                require(page.isFile && page.length() in 1L..MAX_PAGE_BYTES.toLong()) {
                    "本地漫画页文件缺失或大小无效：$entry"
                }
                totalBytes += page.length()
                require(totalBytes <= MAX_TOTAL_IMAGE_BYTES) { "漫画图片总量超过限制" }
            }
            if (manifest.kind == "IMAGE_FOLDER") {
                require(totalBytes == manifest.sizeBytes) { "图片目录总大小与清单不一致" }
            }
        }
    }

    private fun pdfPageCount(file: File): Int =
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
            PdfRenderer(descriptor).use { renderer -> renderer.pageCount }
        }

    private fun renderPdfPage(file: File, pageIndex: Int): ByteArray {
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                require(pageIndex in 0 until renderer.pageCount) { "PDF 页码无效" }
                renderer.openPage(pageIndex).use { page ->
                    val longest = maxOf(page.width, page.height).coerceAtLeast(1)
                    val scale = minOf(1.0, MAX_PDF_EDGE.toDouble() / longest.toDouble())
                    val width = (page.width * scale).toInt().coerceAtLeast(1)
                    val height = (page.height * scale).toInt().coerceAtLeast(1)
                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    try {
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        ByteArrayOutputStream().use { output ->
                            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                                "PDF 页面编码失败"
                            }
                            output.toByteArray().also {
                                require(it.size <= MAX_PAGE_BYTES) { "PDF 渲染后的图片超过 20 MiB" }
                            }
                        }
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
        }
    }

    private fun displayName(uri: Uri, resolver: ContentResolver): String {
        val fromProvider = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
        return (fromProvider ?: uri.lastPathSegment ?: "local-manga-file").take(240)
    }

    private fun detectKind(file: File, displayName: String): String {
        val name = displayName.lowercase(Locale.ROOT)
        val ext = name.substringAfterLast('.', "")
        if (ext in setOf("cbz", "zip", "cbr", "rar", "pdf")) {
            return when (ext) {
                "cbz" -> "CBZ"
                "zip" -> "ZIP"
                "cbr", "rar" -> "CBR"
                else -> "PDF"
            }
        }
        val header = ByteArray(8)
        FileInputStream(file).use { it.read(header) }
        return when {
            header.size >= 5 && header.copyOfRange(0, 5).contentEquals("%PDF-".encodeToByteArray()) -> "PDF"
            header.size >= 4 && header[0] == 0x50.toByte() && header[1] == 0x4b.toByte() -> "ZIP"
            header.size >= 7 && header[0] == 0x52.toByte() && header[1] == 0x61.toByte() &&
                header[2] == 0x72.toByte() -> "CBR"
            else -> error("无法识别文件格式；支持 CBZ、ZIP、CBR/RAR 和 PDF")
        }
    }

    private fun titleFromName(name: String): String {
        val withoutExtension = name.substringBeforeLast('.', name).trim()
        return withoutExtension.ifBlank { "本地漫画" }.take(120)
    }

    private fun ensureRoot() {
        check(root.isDirectory || root.mkdirs()) { "无法创建本地漫画目录" }
    }

    private fun copyBounded(input: InputStream, target: File, limit: Long): Long {
        target.parentFile?.let { check(it.isDirectory || it.mkdirs()) { "无法创建页面目录" } }
        var count = 0L
        target.outputStream().buffered().use { output ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                count += read
                require(count <= limit) { "文件超过允许大小" }
                output.write(buffer, 0, read)
            }
        }
        require(count > 0) { "文件内容为空" }
        return count
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().toHex()
    }

    private fun safeChild(parent: File, relative: String): File {
        require(relative.isNotBlank()) { "本地漫画相对路径为空" }
        val normalized = relative.replace('\\', '/')
        require(!normalized.startsWith("/") && normalized.split('/').none { it.isBlank() || it == "." || it == ".." }) {
            "拒绝不安全的本地漫画相对路径：$relative"
        }
        val rootPath = parent.canonicalFile
        val child = File(rootPath, normalized).canonicalFile
        require(child.path.startsWith(rootPath.path + File.separator)) {
            "拒绝访问漫画目录外的文件：relative=$relative child=$child root=$rootPath"
        }
        return child
    }

    private fun isImageName(name: String): Boolean =
        extension(name) in IMAGE_EXTENSIONS

    private fun extension(name: String): String =
        name.substringAfterLast('.', "").lowercase(Locale.ROOT)

    private fun pageRelativePath(index: Int, ext: String): String =
        "pages/page-" + index.toString().padStart(4, '0') + "." + ext

    private fun naturalSortKey(value: String): String {
        val result = StringBuilder()
        var index = 0
        while (index < value.length) {
            val char = value[index]
            if (char.isDigit()) {
                var end = index
                while (end < value.length && value[end].isDigit()) end++
                val digits = value.substring(index, end)
                result.append('#').append(digits.length.toString().padStart(6, '0'))
                    .append(':').append(digits.padStart(20, '0'))
                index = end
            } else {
                result.append(char.lowercaseChar())
                index++
            }
        }
        return result.toString()
    }

    private fun ByteArray.toHex(): String =
        joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }

    companion object {
        const val MAX_PAGES = 2000
        const val MAX_PAGE_BYTES = 20 * 1024 * 1024
        const val MAX_ARCHIVE_ENTRIES = 10_000
        const val MAX_ARCHIVE_BYTES = 512L * 1024 * 1024
        const val MAX_TOTAL_IMAGE_BYTES = 1024L * 1024 * 1024
        private const val MAX_MANIFEST_BYTES = 2 * 1024 * 1024
        private const val MAX_DIRECTORY_DEPTH = 5
        private const val MAX_DIRECTORY_ITEMS = 5000
        private const val MAX_PDF_EDGE = 2048
        private const val MANIFEST_NAME = "book.json"
        private const val PDF_FILE_NAME = "document.pdf"
        private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")
    }
}

class LocalMangaBookEngine(
    private val repository: LocalMangaImportRepository,
    private val book: LocalMangaBook
) : MangaSourceEngine {
    override val engineId: String = "local-manga-book"

    override suspend fun test(source: SourceDescriptor) = SourceTestReport(
        sourceId = source.id,
        family = SourceFamily.MANGA,
        verification = SourceVerification.CONTENT_PASSED,
        stage = "LOCAL_IMPORT",
        checkedAtEpochMs = System.currentTimeMillis(),
        safeMessage = "本地漫画清单已加载"
    )

    override suspend fun search(source: SourceDescriptor, request: MangaSearchRequest): List<MangaSearchHit> {
        require(source.id == book.sourceId)
        val query = request.keyword.trim()
        return if (query.isBlank() || book.title.contains(query, ignoreCase = true)) {
            listOf(MangaSearchHit(source.id, book.title, null, book.detailUrl, null, "本地文件 · ${book.pageCount} 页"))
        } else emptyList()
    }

    override suspend fun loadDetail(source: SourceDescriptor, detailUrl: String): MangaDetail {
        require(source.id == book.sourceId && detailUrl == book.detailUrl)
        return MangaDetail(source.id, book.title, "本地导入 · ${book.kind} · ${book.pageCount} 页",
            null, book.detailUrl + "/chapter")
    }

    override suspend fun loadChapters(source: SourceDescriptor, detail: MangaDetail): List<MangaChapter> {
        require(source.id == book.sourceId && detail.sourceId == source.id)
        return listOf(MangaChapter("全部页面（${book.pageCount} 页）", book.detailUrl + "/chapter/0", 0))
    }

    override suspend fun loadPages(source: SourceDescriptor, chapter: MangaChapter): List<MangaPageRef> {
        require(source.id == book.sourceId && chapter.url == book.detailUrl + "/chapter/0")
        return book.manifest.pageEntries.indices.map { index ->
            MangaPageRef(index, book.detailUrl + "/page/" + index)
        }
    }

    override suspend fun fetchImage(source: SourceDescriptor, page: MangaPageRef): ByteArray {
        require(source.id == book.sourceId)
        val index = page.imageUrl.substringAfterLast('/').toIntOrNull()
            ?: error("本地漫画页码无效")
        return repository.fetchPage(book, index)
    }
}
