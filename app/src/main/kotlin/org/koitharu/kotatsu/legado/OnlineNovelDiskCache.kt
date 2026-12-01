package org.koitharu.kotatsu.legado

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * Disposable app-private cache. Only title, URLs and plain text are retained;
 * rule variables, headers and cookies are never serialized here.
 * All methods are synchronous: callers use Dispatchers.IO.
 */
internal class OnlineNovelDiskCache(
    private val root: File,
    sourceUrl: String,
    sourceConfiguration: String,
    private val maxBytes: Long = DEFAULT_BYTES,
    private val maxEntries: Int = DEFAULT_FILES,
) {
    private val origin = sourceUrl
    private val prefix = hash(sourceUrl) + "-"
    private val configuration = hash(sourceConfiguration)

    init {
        require(maxBytes > 0 && maxEntries > 0)
    }

    data class Directory(val bookUrl: String, val title: String, val chapters: List<LegadoCssReader.Chapter>)
    data class BookSummary(val bookUrl: String, val title: String)

    fun cachedChapterUrls(bookUrl: String, chapters: List<LegadoCssReader.Chapter>): Set<String> = synchronized(guard) {
        val key = bookKey(bookUrl)
        chapters.filter { chapter ->
            val base = key + "-" + hash(chapter.url)
            val plain = File(root, "$base.txt")
            val rich = File(root, "$base.html")
            (plain.isFile && plain.length() in 1L..MAX_CHAPTER_BYTES.toLong()) ||
                (rich.isFile && rich.length() in 1L..MAX_CHAPTER_BYTES.toLong())
        }.mapTo(HashSet()) { it.url }
    }

    /** Bounded content verification, without changing access times or deleting files. */
    fun verifiedChapterUrls(bookUrl: String, chapters: List<LegadoCssReader.Chapter>): Set<String> =
        synchronized(guard) {
            require(chapters.size <= OnlineNovelCacheBatch.MAX_CHAPTERS)
            chapters.filter { chapter ->
                val plain = read(chapterFile(bookUrl, chapter.url), MAX_CHAPTER_BYTES, touch = false)
                if (!plain.isNullOrBlank() && plain.length <= MAX_CHAPTER_CHARS) true
                else {
                    val rich = read(richFile(bookUrl, chapter.url), MAX_CHAPTER_BYTES, touch = false)
                    rich != null && rich.length <= 4 * 1024 * 1024 &&
                        runCatching {
                            OnlineNovelMixedContent.parse(rich, chapter.url, origin).text.isNotBlank()
                        }.getOrDefault(false)
                }
            }.mapTo(HashSet()) { it.url }
        }

    private fun bookKey(bookUrl: String) = prefix + hash(configuration + ":" + bookUrl)
    private fun directoryFile(bookUrl: String) = File(root, bookKey(bookUrl) + ".dir")
    private fun chapterFile(bookUrl: String, chapterUrl: String) =
        File(root, bookKey(bookUrl) + "-" + hash(chapterUrl) + ".txt")

    private fun richFile(bookUrl: String, chapterUrl: String) =
        File(root, bookKey(bookUrl) + "-" + hash(chapterUrl) + ".html")
    private fun imageFile(bookUrl: String, url: String) =
        File(root, bookKey(bookUrl) + "-" + hash(url) + ".img")

    fun readRich(bookUrl: String, chapterUrl: String): String? = synchronized(guard) {
        read(richFile(bookUrl, chapterUrl), MAX_CHAPTER_BYTES)?.takeIf { it.isNotBlank() && it.length <= 4 * 1024 * 1024 }
    }

    fun writeRich(bookUrl: String, chapterUrl: String, html: String): Boolean = synchronized(guard) {
        if (html.isBlank() || html.length > 4 * 1024 * 1024) return@synchronized false
        write(richFile(bookUrl, chapterUrl), html, MAX_CHAPTER_BYTES)
    }

    fun readImage(bookUrl: String, url: String): ByteArray? = synchronized(guard) {
        readBytes(imageFile(bookUrl, url), MAX_IMAGE_BYTES)
    }

    fun writeImage(bookUrl: String, url: String, bytes: ByteArray): Boolean = synchronized(guard) {
        writeBytes(imageFile(bookUrl, url), bytes, MAX_IMAGE_BYTES)
    }

    fun readChapter(bookUrl: String, chapterUrl: String): String? = synchronized(guard) {
        read(chapterFile(bookUrl, chapterUrl), MAX_CHAPTER_BYTES)
            ?.takeIf { it.isNotBlank() && it.length <= MAX_CHAPTER_CHARS }
    }

    fun writeChapter(bookUrl: String, chapterUrl: String, text: String): Boolean = synchronized(guard) {
        if (text.isBlank() || text.length > MAX_CHAPTER_CHARS) return@synchronized false
        write(chapterFile(bookUrl, chapterUrl), text, MAX_CHAPTER_BYTES)
    }

    fun readDirectory(bookUrl: String): Directory? = synchronized(guard) {
        decode(directoryFile(bookUrl))?.takeIf { it.bookUrl == bookUrl }
    }

    /** Shelf metadata lookup must not extend the cache eviction lifetime. */
    fun peekDirectory(bookUrl: String): Directory? = synchronized(guard) {
        decode(directoryFile(bookUrl), touch = false)?.takeIf { it.bookUrl == bookUrl }
    }

    fun writeDirectory(bookUrl: String, title: String, chapters: List<LegadoCssReader.Chapter>): Boolean =
        synchronized(guard) {
            if (chapters.size !in 1..10_000 || bookUrl.length !in 1..8192 ||
                chapters.map { it.url }.toSet().size != chapters.size) return@synchronized false
            val rows = JSONArray()
            var chars = 0L
            for (chapter in chapters) {
                val volume = chapter.volumeTitle.orEmpty()
                if (chapter.url.length !in 1..8192 || chapter.title.length > 2000 || volume.length > 2000)
                    return@synchronized false
                chars += chapter.url.length + chapter.title.length + volume.length
                if (chars > MAX_DIRECTORY_BYTES) return@synchronized false
                val row = JSONObject().put("url", chapter.url).put("title", chapter.title)
                if (volume.isNotBlank()) row.put("volume", volume)
                rows.put(row)
            }
            val record = JSONObject().put("version", 1).put("book", bookUrl)
                .put("title", title.take(2000)).put("chapters", rows)
            write(directoryFile(bookUrl), record.toString(), MAX_DIRECTORY_BYTES)
        }

    /** Only directories matching the current source configuration are exposed. */
    fun books(): List<BookSummary> = synchronized(guard) {
        val files = entries()
        val names = files.filter { it.length() in 1L..MAX_CHAPTER_BYTES.toLong() }.mapTo(HashSet()) { it.name }
        files.asSequence().filter { it.name.startsWith(prefix) && it.name.endsWith(".dir") }
            .sortedByDescending { it.lastModified() }
            .mapNotNull { file ->
                decode(file, touch = false)?.takeIf { directory ->
                    directoryFile(directory.bookUrl) == file && directory.chapters.any {
                        chapterFile(directory.bookUrl, it.url).name in names || richFile(directory.bookUrl, it.url).name in names
                    }
                }?.let { BookSummary(it.bookUrl, it.title) }
            }.take(100).toList()
    }

    data class CachedBook(
        val bookUrl: String,
        val title: String,
        val totalChapters: Int,
        val cachedChapters: Int,
        val imageFiles: Int,
        val bytes: Long,
    )

    data class Inventory(
        val books: List<CachedBook>,
        val sourceBytes: Long,
        val totalBytes: Long,
        val totalFiles: Int,
        val byteBudget: Long,
        val fileBudget: Int,
    )

    /**
     * Metadata-only snapshot: never touches LRU timestamps. A chapter is counted once
     * if a size-valid text or rich file exists; decoding and image completeness are
     * checked separately by the reader. Source usage includes old configurations.
     */
    fun inventory(): Inventory = synchronized(guard) {
        val files = entries()
        val sourceFiles = files.filter { it.name.startsWith(prefix) }
        Inventory(bookInventory(sourceFiles), sourceFiles.sumOf { it.length() }, files.sumOf { it.length() },
            files.size, maxBytes, maxEntries)
    }

    private fun bookInventory(sourceFiles: List<File>): List<CachedBook> {
        val byBook = sourceFiles.groupBy {
            if (it.name.endsWith(".dir")) it.name.removeSuffix(".dir")
            else it.name.substringBeforeLast('-')
        }
        return byBook.values.mapNotNull { bookFiles ->
            val file = bookFiles.singleOrNull { it.name.endsWith(".dir") } ?: return@mapNotNull null
            val directory = decode(file, touch = false) ?: return@mapNotNull null
            if (directoryFile(directory.bookUrl) != file) return@mapNotNull null
            val chapterNames = bookFiles.asSequence()
                .filter { (it.name.endsWith(".txt") || it.name.endsWith(".html")) &&
                    it.length() in 1L..MAX_CHAPTER_BYTES.toLong() }
                .map { it.name.substringBeforeLast('.').substringAfterLast('-') }.toHashSet()
            val cached = if (chapterNames.isEmpty()) 0 else directory.chapters.count {
                hash(it.url) in chapterNames
            }
            CachedBook(directory.bookUrl, directory.title, directory.chapters.size, cached,
                bookFiles.count { it.name.endsWith(".img") && it.length() in 1L..MAX_IMAGE_BYTES.toLong() },
                bookFiles.sumOf { it.length() }) to file.lastModified()
        }.sortedWith(compareByDescending<Pair<CachedBook, Long>> { it.second }.thenBy { it.first.bookUrl })
            .map { it.first }
    }

    data class LibraryBook(val source: LegadoSourcePreflight.Inspection, val cached: CachedBook)
    data class LibraryInventory(val books: List<LibraryBook>, val totalBytes: Long, val totalFiles: Int,
                                val byteBudget: Long, val fileBudget: Int)

    /** Only exact current-configuration book files; never removes other books or source cookies. */
    fun clearBook(bookUrl: String): Boolean = synchronized(guard) {
        val key = bookKey(bookUrl)
        entries().filter { it.name == "$key.dir" || it.name.startsWith("$key-") }
            .map { it.delete() }.all { it }
    }

    fun clearSource(): Boolean = synchronized(guard) {
        entries().filter { it.name.startsWith(prefix) }.map { it.delete() }.all { it }
    }

    private fun decode(file: File, touch: Boolean = true): Directory? = runCatching {
        val json = JSONObject(read(file, MAX_DIRECTORY_BYTES, touch) ?: return@runCatching null)
        require(json.getInt("version") == 1)
        val book = json.getString("book")
        val title = json.getString("title")
        val rows = json.getJSONArray("chapters")
        require(book.length in 1..8192 && title.length <= 2000 && rows.length() in 1..10_000)
        val chapters = (0 until rows.length()).map { index ->
            val row = rows.getJSONObject(index)
            val url = row.getString("url")
            val name = row.getString("title")
            val volume = row.optString("volume").takeIf { it.isNotBlank() }
            require(url.length in 1..8192 && name.length <= 2000 && (volume?.length ?: 0) <= 2000)
            LegadoCssReader.Chapter(name, url, volumeTitle = volume)
        }
        require(chapters.map { it.url }.toSet().size == chapters.size)
        Directory(book, title, chapters)
    }.getOrNull()

    private fun read(file: File, limit: Int, touch: Boolean = true): String? {
        val bytes = readBytes(file, limit, touch) ?: return null
        return try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: IOException) {
            null
        }
    }

    private fun readBytes(file: File, limit: Int, touch: Boolean = true): ByteArray? {
        if (!file.isFile || file.length() !in 1L..limit.toLong()) return null
        return try {
            val bytes = file.inputStream().use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    if (out.size() > limit - n) return null
                    out.write(buffer, 0, n)
                }
                out.toByteArray()
            }
            if (touch) file.setLastModified(System.currentTimeMillis())
            bytes
        } catch (_: IOException) {
            null
        }
    }

    private fun write(file: File, text: String, limit: Int): Boolean =
        writeBytes(file, text.toByteArray(Charsets.UTF_8), limit)

    private fun writeBytes(file: File, bytes: ByteArray, limit: Int): Boolean {
        if (bytes.size !in 1..limit || bytes.size.toLong() > maxBytes) return false
        if (!root.isDirectory && !root.mkdirs()) return false
        // Stage and fsync before deleting anything. A failed staging write preserves the cache.
        // Recognized entries obey the existing budget; the one temporary file adds at most 8 MiB.
        val stage = File.createTempFile("online-", ".tmp", root)
        try {
            stage.outputStream().use { out -> out.write(bytes); out.fd.sync() }
            val ownDirectory = if (!file.name.endsWith(".dir"))
                file.name.substringBeforeLast('-') + ".dir" else file.name
            val existing = entries().filter { it != file }
            val total = existing.sumOf { it.length() }
            if (!OnlineCacheEviction.fits(total, existing.size, bytes.size.toLong(), maxBytes, maxEntries)) {
                val snapshot = existing.map {
                    OnlineCacheEviction.Entry(it.name, it.length(), it.lastModified())
                }
                val victims = OnlineCacheEviction.victims(snapshot, bytes.size.toLong(), maxBytes, maxEntries, ownDirectory)
                for (victim in victims) {
                    if (!File(root, victim.name).delete()) return false
                }
            }
            Files.move(stage.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            return true
        } finally {
            stage.delete()
        }
    }

    private fun entries(): List<File> = root.listFiles().orEmpty().filter {
        it.isFile && ENTRY_NAME.matches(it.name)
    }

    companion object {
        private val guard = Any()

        /** One root scan, each directory decoded at most once for its registered source. */
        fun libraryInventory(root: File, sources: List<LegadoSourcePreflight.Inspection>): LibraryInventory =
            synchronized(guard) {
                val files = root.listFiles().orEmpty().filter { it.isFile && ENTRY_NAME.matches(it.name) }
                val bySource = files.groupBy { it.name.substringBefore('-') }
                val books = sources.asSequence().filter { it.enabled && it.supportedSubset }
                    .distinctBy { it.url }.flatMap { source ->
                        val cache = OnlineNovelDiskCache(root, source.url, source.original.toString())
                        cache.bookInventory(bySource[hash(source.url)].orEmpty())
                            .asSequence().map { LibraryBook(source, it) }
                    }.sortedWith(compareBy<LibraryBook> { it.cached.title.lowercase(java.util.Locale.ROOT) }
                        .thenBy { it.source.url }.thenBy { it.cached.bookUrl }).toList()
                LibraryInventory(books, files.sumOf { it.length() }, files.size, DEFAULT_BYTES, DEFAULT_FILES)
            }

        private const val DEFAULT_BYTES = 64L * 1024 * 1024
        private const val DEFAULT_FILES = 512
        private val ENTRY_NAME = Regex("[0-9a-f]{64}-[0-9a-f]{64}(?:\\.dir|-[0-9a-f]{64}\\.(?:txt|html|img))")
        private const val MAX_IMAGE_BYTES = 4 * 1024 * 1024
        private const val MAX_CHAPTER_CHARS = 2_000_000
        private const val MAX_CHAPTER_BYTES = 8 * 1024 * 1024
        private const val MAX_DIRECTORY_BYTES = 2 * 1024 * 1024

        private fun hash(value: String): String =
            MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it.toInt() and 255) }
    }
}
