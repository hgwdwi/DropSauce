package org.koitharu.kotatsu.legado

import android.content.Context
import kotlinx.serialization.Serializable
import java.io.File

/** Explicit opt-in portable subset. URLs with query/fragment or credentials are omitted, not rewritten. */
internal class OnlineNovelPortableBackup(context: Context) {
    private val root = File(context.applicationContext.filesDir, "legado")
    private val shelf = OnlineNovelShelfStore(root)
    private val bookmarks = OnlineNovelBookmarkStore(root)
    private val progress = OnlineNovelProgressStore(context)

    @Serializable
    data class Checkpoint(val chapterUrl: String, val offset: Int, val block: Int?, val updatedAt: Long?)

    @Serializable
    data class Book(val entry: OnlineNovelShelfStore.Entry,
                    val bookmarks: List<OnlineNovelBookmarkStore.Bookmark>,
                    val checkpoint: Checkpoint? = null)

    fun count(): Int = shelf.list().count { eligible(it) }

    suspend fun snapshot(): List<Book> = shelf.list().filter(::eligible).map { entry ->
        val key = OnlineNovelBookmarkStore.key(entry.sourceUrl, entry.bookUrl, entry.sourceFingerprint)
        val marks = bookmarks.list(key).filter { safeChapter(entry, it.chapterUrl) }
        val position = progress.loadRecord(entry.sourceUrl, entry.bookUrl)?.let {
            Checkpoint(it.position.chapterUrl, it.position.characterOffset, it.position.blockIndex, it.updatedAt)
        }?.takeIf { validCheckpoint(entry, it) }
        // Keep the RC14 portable schema unchanged; user labels are local-only for now.
        Book(entry.copy(labels = emptyList()), marks, position)
    }

    /** Restore only against an already reviewed, exact matching source. Never install source rules. */
    suspend fun restore(book: Book) {
        val entry = book.entry.copy(labels = emptyList())
        require(eligible(entry) && book.bookmarks.size <= OnlineNovelBookmarkStore.MAX_PER_BOOK)
        val key = OnlineNovelBookmarkStore.key(entry.sourceUrl, entry.bookUrl, entry.sourceFingerprint)
        require(book.bookmarks.all { it.bookKey == key && safeChapter(entry, it.chapterUrl) })
        require(book.checkpoint == null || validCheckpoint(entry, book.checkpoint))
        require(shelf.resolve(entry, LegadoSourceStore(root).list()) != null) { "Matching source required" }
        val existing = shelf.restoreMissing(entry)
        require(existing.sourceFingerprint == entry.sourceFingerprint) { "Existing source configuration differs" }
        bookmarks.restoreMissing(key, book.bookmarks)
        book.checkpoint?.let {
            progress.restoreMissing(entry.sourceUrl, entry.bookUrl,
                OnlineNovelProgressStore.Record(OnlineNovelSession.Position(it.chapterUrl, it.offset, it.block), it.updatedAt))
        }
    }

    companion object {
        fun safeUrl(value: String): Boolean = runCatching {
            val url = LegadoUrl.parse(value)
            value == value.trim() && url.encodedQuery == null && url.encodedFragment == null &&
                value.none { it.isISOControl() }
        }.getOrDefault(false)

        fun eligible(entry: OnlineNovelShelfStore.Entry): Boolean =
            safeUrl(entry.sourceUrl) && safeUrl(entry.bookUrl) &&
                LegadoRedirectPolicy.isSameOrigin(LegadoUrl.parse(entry.sourceUrl), LegadoUrl.parse(entry.bookUrl))

        private fun safeChapter(entry: OnlineNovelShelfStore.Entry, chapter: String): Boolean =
            safeUrl(chapter) && LegadoRedirectPolicy.isSameOrigin(LegadoUrl.parse(entry.sourceUrl), LegadoUrl.parse(chapter))

        private fun validCheckpoint(entry: OnlineNovelShelfStore.Entry, value: Checkpoint): Boolean =
            safeChapter(entry, value.chapterUrl) && value.offset in 0..2_000_000 &&
                (value.block == null || value.block in 0..2_000_000) &&
                (value.updatedAt == null || value.updatedAt > 0)
    }
}
