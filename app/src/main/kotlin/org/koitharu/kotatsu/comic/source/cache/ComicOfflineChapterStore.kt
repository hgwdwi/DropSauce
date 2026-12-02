package org.koitharu.kotatsu.comic.source.cache

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.koitharu.kotatsu.comic.source.ComicPage
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

internal data class ComicOfflineChapterSnapshot(
    val totalPages: Int,
    val downloadedPages: Int,
    val totalBytes: Long,
    val isComplete: Boolean,
)

internal class ComicOfflineChapterStore(
    private val root: File,
    private val maxTotalBytes: Long = DEFAULT_TOTAL_BYTES,
    private val maxChapterBytes: Long = DEFAULT_CHAPTER_BYTES,
    private val maxChapters: Int = DEFAULT_CHAPTERS,
) {
    init {
        require(maxTotalBytes > 0 && maxChapterBytes > 0 && maxChapterBytes <= maxTotalBytes)
        require(maxChapters > 0)
    }

    fun readPage(page: ComicPage, pageCount: Int, sourceScope: String): CachedComicPageImage? =
        synchronized(guard) {
            validatePage(page, pageCount)
            val key = chapterKey(page.sourceId, page.chapterUrl, sourceScope)
            val directory = chapterDirectory(key)
            val manifest = readManifest(directory) ?: return@synchronized null
            if (manifest.pageCount != pageCount) return@synchronized null
            val entry = manifest.pages[page.index] ?: return@synchronized null
            if (entry.key != ComicPageCacheKey.create(page, sourceScope)) return@synchronized null
            val file = pageFile(directory, entry) ?: return@synchronized null
            val bytes = readBounded(file, entry.bytes)
            if (bytes == null || sha256(bytes) != entry.sha256 || !hasImageSignature(entry.mime, bytes)) {
                invalidate(directory, manifest, page.index, entry)
                return@synchronized null
            }
            directory.setLastModified(System.currentTimeMillis())
            CachedComicPageImage(entry.mime, bytes)
        }

    fun putPage(
        page: ComicPage,
        pageCount: Int,
        sourceScope: String,
        mime: String,
        bytes: ByteArray,
    ) = synchronized(guard) {
        validatePage(page, pageCount)
        require(bytes.size in 1..MAX_PAGE_BYTES) { "Comic page exceeds the offline size limit" }
        require(hasImageSignature(mime, bytes)) { "Comic page MIME signature mismatch" }

        val chapterKey = chapterKey(page.sourceId, page.chapterUrl, sourceScope)
        if (!root.isDirectory) require(root.mkdirs()) { "Cannot create offline comic storage" }
        val directory = chapterDirectory(chapterKey)
        if (!directory.isDirectory) require(directory.mkdirs()) { "Cannot create offline chapter directory" }

        val prior = readManifest(directory)
        val manifest = if (prior?.pageCount == pageCount) prior else Manifest(chapterKey, pageCount, emptyMap())
        // Remove crash leftovers before calculating the exact budget delta.
        cleanOrphans(directory, manifest)
        val pageKey = ComicPageCacheKey.create(page, sourceScope)
        val digest = sha256(bytes)
        val extension = if (mime == MIME_JPEG) "jpg" else "png"
        val fileName = "$pageKey-$digest.$extension"
        val target = File(directory, fileName)
        val previousEntry = manifest.pages[page.index]
        val previousFile = previousEntry?.let { pageFile(directory, it) }
        val existingTargetValid = target.isFile &&
            target.length() == bytes.size.toLong() &&
            readBounded(target, bytes.size.toLong())?.let(::sha256) == digest
        val addedBytes = if (existingTargetValid) 0L else bytes.size.toLong()
        val removedBytes = previousFile?.takeIf { it != target && it.isFile }?.length() ?: 0L
        val entry = PageEntry(pageKey, fileName, mime, bytes.size.toLong(), digest)
        val updated = manifest.copy(pages = manifest.pages + (page.index to entry))
        val manifestFile = File(directory, MANIFEST_FILE)
        val oldManifestBytes = manifestFile.takeIf(File::isFile)?.length() ?: 0L
        val encodedManifest = encodeManifest(updated)
        val manifestDelta = encodedManifest.size.toLong() - oldManifestBytes
        val delta = addedBytes - removedBytes + manifestDelta

        require(directoryBytes(directory) + delta <= maxChapterBytes) {
            "Offline chapter storage limit reached"
        }
        ensureCapacity(directory, delta)

        var createdTarget = false
        try {
            if (!existingTargetValid) {
                writeAtomically(target, bytes)
                createdTarget = true
            }
            writeManifest(directory, encodedManifest)
            previousFile?.takeIf { it != target }?.delete()
            cleanOrphans(directory, updated)
            directory.setLastModified(System.currentTimeMillis())
        } catch (error: Throwable) {
            if (createdTarget && previousFile != target) target.delete()
            throw error
        }
    }

    fun snapshot(pages: List<ComicPage>, sourceScope: String): ComicOfflineChapterSnapshot =
        synchronized(guard) {
            validatePages(pages)
            val first = pages.first()
            val chapterKey = chapterKey(first.sourceId, first.chapterUrl, sourceScope)
            val manifest = readManifest(chapterDirectory(chapterKey))
            var downloaded = 0
            var bytes = 0L
            for (page in pages) {
                val cached = readPage(page, pages.size, sourceScope)
                if (cached != null) {
                    downloaded++
                    bytes += cached.bytes.size
                }
            }
            val matchingManifest = manifest?.pageCount == pages.size
            ComicOfflineChapterSnapshot(
                totalPages = pages.size,
                downloadedPages = downloaded,
                totalBytes = bytes,
                isComplete = matchingManifest && downloaded == pages.size,
            )
        }

    fun deleteChapter(sourceId: String, chapterUrl: String, sourceScope: String): Boolean =
        synchronized(guard) {
            val directory = chapterDirectory(chapterKey(sourceId, chapterUrl, sourceScope))
            !directory.exists() || directory.deleteRecursively()
        }

    fun totalBytes(): Long = synchronized(guard) {
        root.listFiles().orEmpty().filter(File::isDirectory).sumOf(::directoryBytes)
    }

    fun chapterCount(): Int = synchronized(guard) {
        root.listFiles().orEmpty().count(File::isDirectory)
    }

    fun clearAll(): Boolean = synchronized(guard) {
        !root.exists() || root.deleteRecursively()
    }

    private fun ensureCapacity(current: File, delta: Long) {
        var directories = root.listFiles().orEmpty().filter(File::isDirectory)
        var totalBytes = directories.sumOf(::directoryBytes)
        val additionalDirectory = if (current in directories) 0 else 1
        var overBytes = totalBytes + delta > maxTotalBytes
        var overCount = directories.size + additionalDirectory > maxChapters
        for (victim in directories.filter { it != current }.sortedBy { it.lastModified() }) {
            if (!overBytes && !overCount) break
            val victimBytes = directoryBytes(victim)
            if (!victim.deleteRecursively()) continue
            totalBytes -= victimBytes
            directories = directories - victim
            overBytes = totalBytes + delta > maxTotalBytes
            overCount = directories.size + additionalDirectory > maxChapters
        }
        require(!overBytes && !overCount) { "Offline comic storage budget is exhausted" }
    }

    private fun invalidate(directory: File, manifest: Manifest, index: Int, entry: PageEntry) {
        val updated = manifest.copy(pages = manifest.pages - index)
        runCatching { writeManifest(directory, updated) }
        pageFile(directory, entry)?.delete()
    }

    private fun cleanOrphans(directory: File, manifest: Manifest) {
        val referenced = manifest.pages.values.mapTo(HashSet()) { it.fileName }
        directory.listFiles().orEmpty().filter { it.isFile && it.name != MANIFEST_FILE }
            .filterNot { it.name in referenced }
            .forEach(File::delete)
    }

    private fun readManifest(directory: File): Manifest? = runCatching {
        val file = File(directory, MANIFEST_FILE)
        require(file.isFile && file.length() in 1..MAX_MANIFEST_BYTES.toLong())
        val document = JSON.decodeFromString(ManifestDocument.serializer(), file.readText(Charsets.UTF_8))
        require(document.version == VERSION)
        val key = document.chapterKey
        require(CHAPTER_KEY.matches(key) && directory.name == key)
        val count = document.pageCount
        require(count in 1..MAX_PAGES && document.pages.size <= count)
        val entries = LinkedHashMap<Int, PageEntry>()
        for (row in document.pages) {
            val index = row.index
            val pageKey = row.key
            val fileName = row.fileName
            val mime = row.mime
            val size = row.bytes
            val digest = row.sha256
            require(index in 0 until count && entries[index] == null)
            require(PAGE_KEY.matches(pageKey) && SHA256.matches(digest))
            require(mime == MIME_JPEG || mime == MIME_PNG)
            require(size in 1..MAX_PAGE_BYTES.toLong())
            val extension = if (mime == MIME_JPEG) "jpg" else "png"
            require(fileName == "$pageKey-$digest.$extension" && PAGE_FILE.matches(fileName))
            entries[index] = PageEntry(pageKey, fileName, mime, size, digest)
        }
        Manifest(key, count, entries)
    }.getOrNull()

    private fun encodeManifest(manifest: Manifest): ByteArray {
        val document = ManifestDocument(
            version = VERSION,
            chapterKey = manifest.chapterKey,
            pageCount = manifest.pageCount,
            pages = manifest.pages.toSortedMap().map { (index, entry) ->
                PageDocument(index, entry.key, entry.fileName, entry.mime, entry.bytes, entry.sha256)
            },
        )
        val json = JSON.encodeToString(ManifestDocument.serializer(), document)
            .toByteArray(Charsets.UTF_8)
        require(json.size <= MAX_MANIFEST_BYTES)
        return json
    }

    private fun writeManifest(directory: File, manifest: Manifest) {
        writeManifest(directory, manifest, encodeManifest(manifest))
    }

    private fun writeManifest(directory: File, encoded: ByteArray) {
        require(encoded.size <= MAX_MANIFEST_BYTES)
        writeAtomically(File(directory, MANIFEST_FILE), encoded)
    }

    private fun pageFile(directory: File, entry: PageEntry): File? {
        if (!PAGE_FILE.matches(entry.fileName)) return null
        val file = File(directory, entry.fileName)
        return file.takeIf { it.parentFile == directory }
    }

    private fun writeAtomically(target: File, bytes: ByteArray) {
        val directory = requireNotNull(target.parentFile)
        val stage = File.createTempFile("offline-", ".tmp", directory)
        try {
            FileOutputStream(stage).use { output ->
                output.write(bytes)
                output.fd.sync()
            }
            Files.move(
                stage.toPath(),
                target.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } finally {
            stage.delete()
        }
    }

    private fun readBounded(file: File, expectedBytes: Long): ByteArray? {
        if (!file.isFile || expectedBytes !in 1..MAX_PAGE_BYTES.toLong() ||
            file.length() != expectedBytes) return null
        return runCatching {
            file.inputStream().use { input ->
                val bytes = input.readBytes()
                bytes.takeIf { it.size.toLong() == expectedBytes }
            }
        }.getOrNull()
    }

    private fun validatePage(page: ComicPage, pageCount: Int) {
        require(pageCount in 1..MAX_PAGES)
        require(page.index in 0 until pageCount)
        require(page.sourceId.isNotBlank() && page.sourceId.length <= 128)
        require(page.chapterUrl.length in 1..8192 && page.url.length in 1..8192)
    }

    private fun validatePages(pages: List<ComicPage>) {
        require(pages.isNotEmpty() && pages.size <= MAX_PAGES)
        val first = pages.first()
        require(pages.withIndex().all { (index, page) ->
            page.index == index && page.sourceId == first.sourceId &&
                page.chapterUrl == first.chapterUrl && page.url.isNotBlank() && page.url.length <= 8192
        })
        require(pages.map { it.url }.distinct().size == pages.size)
    }

    private fun chapterDirectory(key: String) = File(root, key)

    private fun directoryBytes(directory: File): Long =
        directory.walkTopDown().filter(File::isFile).sumOf { it.length() }

    private fun chapterKey(sourceId: String, chapterUrl: String, sourceScope: String): String =
        "comic-offline-v1-" + hashFields(listOf(sourceId, sourceScope, chapterUrl))

    private fun hashFields(fields: List<String>): String {
        val digest = MessageDigest.getInstance("SHA-256")
        fields.forEach { field ->
            val bytes = field.toByteArray(Charsets.UTF_8)
            digest.update(byteArrayOf(
                (bytes.size ushr 24).toByte(),
                (bytes.size ushr 16).toByte(),
                (bytes.size ushr 8).toByte(),
                bytes.size.toByte(),
            ))
            digest.update(bytes)
        }
        return digest.digest().toHex()
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

    private fun ByteArray.toHex(): String {
        val hex = "0123456789abcdef"
        return buildString(size * 2) {
            for (byte in this@toHex) {
                val value = byte.toInt() and 0xff
                append(hex[value ushr 4])
                append(hex[value and 0x0f])
            }
        }
    }

    private fun hasImageSignature(mime: String, bytes: ByteArray): Boolean = when (mime) {
        MIME_JPEG -> bytes.size >= 3 && bytes[0] == 0xff.toByte() &&
            bytes[1] == 0xd8.toByte() && bytes[2] == 0xff.toByte()
        MIME_PNG -> bytes.size >= PNG_SIGNATURE.size &&
            PNG_SIGNATURE.indices.all { bytes[it] == PNG_SIGNATURE[it] }
        else -> false
    }

    private data class Manifest(
        val chapterKey: String,
        val pageCount: Int,
        val pages: Map<Int, PageEntry>,
    )

    private data class PageEntry(
        val key: String,
        val fileName: String,
        val mime: String,
        val bytes: Long,
        val sha256: String,
    )

    @Serializable
    private data class ManifestDocument(
        val version: Int,
        val chapterKey: String,
        val pageCount: Int,
        val pages: List<PageDocument>,
    )

    @Serializable
    private data class PageDocument(
        val index: Int,
        val key: String,
        val fileName: String,
        val mime: String,
        val bytes: Long,
        val sha256: String,
    )

    private companion object {
        val JSON = Json { encodeDefaults = true }
        val guard = Any()
        const val VERSION = 1
        const val MAX_PAGES = 10_000
        const val MAX_PAGE_BYTES = 16 * 1024 * 1024
        const val MAX_MANIFEST_BYTES = 4 * 1024 * 1024
        const val DEFAULT_TOTAL_BYTES = 1024L * 1024 * 1024
        const val DEFAULT_CHAPTER_BYTES = 512L * 1024 * 1024
        const val DEFAULT_CHAPTERS = 100
        const val MANIFEST_FILE = "manifest.json"
        const val MIME_JPEG = "image/jpeg"
        const val MIME_PNG = "image/png"
        val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)
        val CHAPTER_KEY = Regex("comic-offline-v1-[0-9a-f]{64}")
        val PAGE_KEY = Regex("comicv1-[0-9a-f]{64}")
        val SHA256 = Regex("[0-9a-f]{64}")
        val PAGE_FILE = Regex("comicv1-[0-9a-f]{64}-[0-9a-f]{64}\\.(jpg|png)")
    }
}
