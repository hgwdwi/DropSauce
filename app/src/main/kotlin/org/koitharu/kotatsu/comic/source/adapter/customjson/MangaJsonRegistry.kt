package org.koitharu.kotatsu.comic.source.adapter.customjson

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.koitharu.kotatsu.comic.source.ComicWork
import org.koitharu.kotatsu.comic.source.ComicChapter
import org.koitharu.kotatsu.comic.source.ComicPage
import org.koitharu.kotatsu.legado.LegadoUrl
import org.koitharu.kotatsu.legado.LegadoRedirectPolicy
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/** Local-only JSON comic registry, independent of the existing CSS and novel registries. */
internal class MangaJsonRegistry(private val directory: File) {
    @Serializable
    data class Entry(val id: String, val raw: String, val enabled: Boolean = false) {
        fun config() = MangaJsonConfig.parse(raw)
        val sourceId: String get() = "custom-json:$id"
        val cacheScope: String get() = "$sourceId\n$raw"
    }

    @Serializable
    data class Book(val sourceId: String, val url: String, val title: String,
        val chapterUrl: String? = null, val pageUrl: String? = null)

    data class ShelfRow(val entry: Entry, val book: Book)

    @Serializable
    private data class State(val version: Int = 1, val entries: List<Entry> = emptyList(),
        val books: List<Book> = emptyList())

    private val file = File(directory, "manga-json-v1.json")

    fun list(): List<Entry> = synchronized(guard) { read().entries }

    fun create(raw: String): Entry = synchronized(guard) {
        val config = MangaJsonConfig.parse(raw)
        val state = read()
        require(state.entries.size < MAX_ENTRIES)
        require(state.entries.none { it.config().endpoint() == config.endpoint() &&
            it.config().searchParameter == config.searchParameter }) { "Duplicate JSON comic endpoint" }
        val entry = Entry(UUID.randomUUID().toString(), raw)
        write(state.copy(entries = state.entries + entry))
        entry
    }

    /** Replaces rules without changing source identity; edited sources are disabled until retested. */
    fun update(expected: Entry, raw: String): Entry = synchronized(guard) {
        val config = MangaJsonConfig.parse(raw)
        val state = read()
        require(expected in state.entries) { "JSON comic source changed" }
        require(state.entries.none { it.id != expected.id &&
            it.config().endpoint() == config.endpoint() &&
            it.config().searchParameter == config.searchParameter }) { "Duplicate JSON comic endpoint" }
        val updated = expected.copy(raw = raw, enabled = false)
        // A saved work must remain reachable under the edited base origin. A stale
        // chapter/page checkpoint is optional: clear it when the edited rules or CDN
        // no longer accept its URLs, rather than blocking an otherwise safe source edit.
        val updatedBooks = state.books.map { book ->
            if (book.sourceId != expected.sourceId) {
                book
            } else {
                val withoutCheckpoint = book.copy(chapterUrl = null, pageUrl = null)
                validateBook(updated, withoutCheckpoint)
                if (book.chapterUrl == null && book.pageUrl == null) {
                    book
                } else {
                    try {
                        validateBook(updated, book)
                        book
                    } catch (_: IllegalArgumentException) {
                        withoutCheckpoint
                    }
                }
            }
        }
        write(state.copy(
            entries = state.entries.map { if (it.id == expected.id) updated else it },
            books = updatedBooks,
        ))
        updated
    }

    fun setEnabled(expected: Entry, enabled: Boolean): Entry = synchronized(guard) {
        val state = read()
        require(expected in state.entries) { "JSON comic source changed" }
        val updated = expected.copy(enabled = enabled)
        write(state.copy(entries = state.entries.map { if (it == expected) updated else it }))
        updated
    }

    fun remove(expected: Entry) = synchronized(guard) {
        val state = read()
        require(expected in state.entries) { "JSON comic source changed" }
        write(state.copy(entries = state.entries.filterNot { it == expected },
            books = state.books.filterNot { it.sourceId == expected.sourceId }))
    }

    fun requireEnabled(expected: Entry) = synchronized(guard) {
        require(expected.enabled && expected in read().entries) { "JSON comic source disabled or changed" }
    }

    fun shelf(): List<ShelfRow> = synchronized(guard) {
        val state = read()
        val byId = state.entries.associateBy { it.sourceId }
        state.books.map { ShelfRow(requireNotNull(byId[it.sourceId]), it) }
    }

    fun saveBook(entry: Entry, work: ComicWork): Book = synchronized(guard) {
        val state = read()
        require(entry.enabled && entry in state.entries && work.sourceId == entry.sourceId)
        val book = Book(entry.sourceId, work.url, work.title)
        validateBook(entry, book)
        state.books.firstOrNull { it.sourceId == book.sourceId && it.url == book.url }?.let { return@synchronized it }
        require(state.books.size < MAX_BOOKS)
        write(state.copy(books = state.books + book))
        book
    }

    fun removeBook(entry: Entry, expected: Book) = synchronized(guard) {
        val state = read()
        require(entry in state.entries && expected.sourceId == entry.sourceId && expected in state.books)
        write(state.copy(books = state.books.filterNot { it == expected }))
    }

    /** The caller supplies the actual decoded page from the current validated chapter list. */
    fun checkpoint(entry: Entry, work: ComicWork, chapter: ComicChapter, page: ComicPage): Book =
        synchronized(guard) {
            val state = read()
            require(entry.enabled && entry in state.entries && work.sourceId == entry.sourceId)
            require(chapter.sourceId == entry.sourceId && chapter.workUrl == work.url)
            require(page.sourceId == entry.sourceId && page.chapterUrl == chapter.url && page.index >= 0)
            val old = state.books.single { it.sourceId == work.sourceId && it.url == work.url }
            val updated = old.copy(chapterUrl = chapter.url, pageUrl = page.url)
            validateBook(entry, updated)
            write(state.copy(books = state.books.map { if (it == old) updated else it }))
            updated
        }

    fun resumeIndex(book: Book?, chapter: ComicChapter, pages: List<ComicPage>): Int? {
        if (book == null || book.sourceId != chapter.sourceId || book.url != chapter.workUrl ||
            book.chapterUrl != chapter.url || book.pageUrl == null) return null
        return pages.indexOfFirst { it.sourceId == chapter.sourceId && it.chapterUrl == chapter.url &&
            it.url == book.pageUrl }.takeIf { it >= 0 }
    }

    private fun validateBook(entry: Entry, book: Book) {
        require(book.sourceId == entry.sourceId && book.title.isNotBlank() &&
            book.title.length <= 300 && book.title.none { it.isISOControl() })
        val config = entry.config()
        fun target(raw: String, image: Boolean) {
            val url = LegadoUrl.parse(raw)
            require(url.isHttps && url.fragment == null && url.toString() == raw)
            require(LegadoRedirectPolicy.isSameOrigin(config.base(), url) ||
                (image && config.imageCdn()?.let { LegadoRedirectPolicy.isSameOrigin(it, url) } == true))
        }
        target(book.url, false)
        require((book.chapterUrl == null) == (book.pageUrl == null))
        book.chapterUrl?.let { target(it, false) }
        book.pageUrl?.let { target(it, true) }
    }

    /** Explicit factory for engine integration. Does not start requests. */
    fun adapter(entry: Entry, allowed: () -> Boolean): MangaJsonAdapter {
        val config = entry.config()
        return MangaJsonAdapter(
            sourceId = entry.sourceId,
            name = config.name,
            base = config.base(),
            searchEndpoint = config.endpoint(),
            searchParameter = config.searchParameter,
            searchRules = config.search.rules(),
            chapterRules = config.chapters.rules(),
            pageRules = config.pages.rules(),
            cdn = config.imageCdn(),
            enabled = entry.enabled,
            ensureSourceEnabled = { withContext(Dispatchers.IO) { requireEnabled(entry) } },
            allowed = allowed,
            htmlSearchRules = config.search.htmlRules(),
            htmlChapterRules = config.chapters.htmlRules(),
            htmlPageRules = config.pages.htmlRules(),
            searchMode = config.searchMode,
        )
    }

    private fun read(): State {
        if (!file.exists()) return State()
        require(file.length() in 1..MAX_BYTES.toLong())
        val state = Json.decodeFromString(State.serializer(), file.readText(Charsets.UTF_8))
        require(state.version == 1 && state.entries.size <= MAX_ENTRIES)
        require(state.entries.map { it.id }.distinct().size == state.entries.size)
        val identities = state.entries.map {
            require(UUID.fromString(it.id).toString() == it.id)
            val config = it.config()
            config.endpoint() to config.searchParameter
        }
        require(identities.distinct().size == identities.size)
        require(state.books.size <= MAX_BOOKS && state.books.map { it.sourceId to it.url }.distinct().size == state.books.size)
        val byId = state.entries.associateBy { it.sourceId }
        state.books.forEach { validateBook(requireNotNull(byId[it.sourceId]), it) }
        return state
    }

    private fun write(state: State) {
        val bytes = Json.encodeToString(State.serializer(), state).toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_BYTES)
        require(directory.isDirectory || directory.mkdirs())
        val temp = File.createTempFile("manga-json-", ".tmp", directory)
        try {
            temp.outputStream().use { it.write(bytes); it.fd.sync() }
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temp.delete()
        }
    }

    private companion object {
        val guard = Any()
        const val MAX_ENTRIES = 50
        const val MAX_BOOKS = 200
        const val MAX_BYTES = 2 * 1024 * 1024
    }
}
