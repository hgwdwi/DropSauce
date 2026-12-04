package org.koitharu.kotatsu.legado

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/** Separate from Legado novels and native manga IDs. All disk calls belong on IO. */
internal class MangaWorkshopRegistry(private val directory: File) {
    private val file = File(directory, "manga-workshop-v1.json")

    @Serializable
    data class Entry(val id: String, val raw: String, val cdn: String, val enabled: Boolean = false) {
        fun source() = MangaWorkshopSource.parse(raw)
    }

    @Serializable
    data class Book(val sourceId: String, val url: String, val title: String,
        val chapterUrl: String? = null, val pageUrl: String? = null)

    @Serializable
    private data class Registry(val version: Int = 1, val sources: List<Entry> = emptyList(),
        val books: List<Book> = emptyList())

    data class ShelfRow(val source: Entry, val book: Book)

    /** One consistent local snapshot; disabled sources remain visible but cannot be opened. */
    fun shelf(): List<ShelfRow> = synchronized(guard) {
        val data = read()
        val byId = data.sources.associateBy { it.id }
        data.books.map { ShelfRow(requireNotNull(byId[it.sourceId]), it) }
    }

    fun list(): List<Entry> = synchronized(guard) { read().sources }
    fun books(entry: Entry): List<Book> = synchronized(guard) {
        val data = read()
        require(entry in data.sources)
        data.books.filter { it.sourceId == entry.id }
    }

    fun create(raw: String, cdnRaw: String): Entry = synchronized(guard) {
        val source = MangaWorkshopSource.parse(raw)
        require(source.base.host != "example.invalid" && !source.base.host.endsWith(".example.invalid"))
        val cdn = MangaWorkshopSource.cdnOrigin(cdnRaw)?.toString().orEmpty()
        val data = read()
        require(data.sources.size < 50 && data.sources.none { it.source().base == source.base }) {
            "Duplicate source or registry full"
        }
        val entry = Entry(UUID.randomUUID().toString(), raw, cdn)
        write(data.copy(sources = data.sources + entry))
        entry
    }

    data class BatchCreateResult(val saved: Int, val duplicates: Int)

    /** Validate all candidates before a single atomic write. Existing entries are never modified. */
    fun createDisabledBatch(raws: List<String>): BatchCreateResult = synchronized(guard) {
        require(raws.size in 1..2000)
        val validated = raws.map { raw ->
            val source = MangaWorkshopSource.parse(raw)
            require(source.base.host != "example.invalid" && !source.base.host.endsWith(".example.invalid"))
            raw to source.base
        }
        val data = read()
        val seen = data.sources.map { it.source().base }.toMutableSet()
        val additions = validated.mapNotNull { (raw, base) ->
            if (seen.add(base)) Entry(UUID.randomUUID().toString(), raw, "") else null
        }
        require(data.sources.size + additions.size <= 50) { "Registry full" }
        if (additions.isNotEmpty()) write(data.copy(sources = data.sources + additions))
        BatchCreateResult(additions.size, raws.size - additions.size)
    }

    fun setEnabled(expected: Entry, enabled: Boolean): Entry = synchronized(guard) {
        val data = read()
        require(expected in data.sources) { "Source changed" }
        val next = expected.copy(enabled = enabled)
        write(data.copy(sources = data.sources.map { if (it == expected) next else it }))
        next
    }

    fun requireEnabled(expected: Entry) = synchronized(guard) {
        require(expected.enabled && expected in read().sources) { "Source disabled or changed" }
    }

    fun remove(expected: Entry) = synchronized(guard) {
        val data = read()
        require(expected in data.sources)
        write(data.copy(sources = data.sources.filterNot { it == expected },
            books = data.books.filterNot { it.sourceId == expected.id }))
    }

    fun saveBook(entry: Entry, item: MangaWorkshopSource.Item): Book = synchronized(guard) {
        val data = read()
        require(entry.enabled && entry in data.sources)
        val url = MangaWorkshopOnline.chapterUrl(entry.source(), item.url).toString()
        require(item.title.isNotBlank() && item.title.length <= 300)
        data.books.firstOrNull { it.sourceId == entry.id && it.url == url }?.let { return@synchronized it }
        require(data.books.size < 200)
        val book = Book(entry.id, url, item.title)
        write(data.copy(books = data.books + book))
        book
    }

    fun removeBook(entry: Entry, expected: Book) = synchronized(guard) {
        val data = read()
        require(entry in data.sources && expected.sourceId == entry.id && expected in data.books)
        write(data.copy(books = data.books.filterNot { it == expected }))
    }

    /** Save only the actual decoded page, with no ordinal or percent fallback on restore. */
    fun checkpoint(entry: Entry, book: Book, chapter: MangaWorkshopOnline.Chapter, index: Int): Book = synchronized(guard) {
        val data = read()
        require(entry.enabled && entry in data.sources && book in data.books && book.sourceId == entry.id)
        val source = entry.source()
        require(chapter.source == source && chapter.cdn == MangaWorkshopSource.cdnOrigin(entry.cdn))
        val chapterUrl = MangaWorkshopOnline.chapterUrl(source, chapter.url).toString()
        val page = MangaWorkshopSource.imageTarget(source, LegadoUrl.parse(chapterUrl), chapter.pages[index], chapter.cdn)
        val next = book.copy(chapterUrl = chapterUrl, pageUrl = page)
        write(data.copy(books = data.books.map { if (it == book) next else it }))
        next
    }

    fun resumeIndex(book: Book, chapter: MangaWorkshopOnline.Chapter): Int? {
        if (book.chapterUrl != chapter.url || book.pageUrl == null) return null
        return chapter.pages.indexOf(book.pageUrl).takeIf { it >= 0 }
    }

    /** Prefer an exact saved page URL; otherwise use the caller's bounded chapter entry point. */
    fun initialPageIndex(
        book: Book?,
        chapter: MangaWorkshopOnline.Chapter,
        fallbackIndex: Int,
    ): Int {
        require(chapter.pages.isNotEmpty()) { "Cannot open a chapter without pages" }
        return (book?.let { resumeIndex(it, chapter) } ?: fallbackIndex)
            .coerceIn(chapter.pages.indices)
    }

    private fun read(): Registry {
        if (!file.exists()) return Registry()
        require(file.length() <= MAX_BYTES)
        val data = Json.decodeFromString(Registry.serializer(), file.readText(Charsets.UTF_8))
        require(data.version == 1 && data.sources.size <= 50 && data.books.size <= 200)
        require(data.sources.map { it.id }.distinct().size == data.sources.size)
        require(data.sources.map { it.source().base }.distinct().size == data.sources.size)
        val sources = data.sources.associateBy { it.id }
        for (entry in data.sources) {
            UUID.fromString(entry.id)
            MangaWorkshopSource.cdnOrigin(entry.cdn)
            require(entry.source().base.host != "example.invalid" && !entry.source().base.host.endsWith(".example.invalid"))
        }
        require(data.books.map { it.sourceId to it.url }.distinct().size == data.books.size)
        for (book in data.books) {
            val entry = requireNotNull(sources[book.sourceId])
            val source = entry.source()
            require(book.title.isNotBlank() && book.title.length <= 300)
            MangaWorkshopOnline.chapterUrl(source, book.url)
            require((book.chapterUrl == null) == (book.pageUrl == null))
            if (book.chapterUrl != null && book.pageUrl != null) {
                val url = MangaWorkshopOnline.chapterUrl(source, book.chapterUrl)
                MangaWorkshopSource.imageTarget(source, url, book.pageUrl, MangaWorkshopSource.cdnOrigin(entry.cdn))
            }
        }
        return data
    }

    private fun write(data: Registry) {
        val bytes = Json.encodeToString(Registry.serializer(), data).toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_BYTES)
        require(directory.isDirectory || directory.mkdirs())
        val temp = File.createTempFile("manga-workshop-", ".tmp", directory)
        try {
            temp.outputStream().use { it.write(bytes); it.fd.sync() }
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temp.delete()
        }
    }

    private companion object {
        val guard = Any()
        const val MAX_BYTES = 2 * 1024 * 1024
    }
}
