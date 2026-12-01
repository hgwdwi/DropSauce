package org.koitharu.kotatsu.legado

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.jsoup.Jsoup

/**
 * One explicitly opened book. Serializes navigation and prefetch, retains only
 * bounded plain text, and commits a position only after a successful load.
 * No UI, disk persistence, WebView, or implicit network requests in the constructor.
 */
internal class OnlineNovelSession(
    chapters: List<LegadoCssReader.Chapter>,
    private val loadText: suspend (LegadoCssReader.Chapter) -> String,
    private val cacheLimitChars: Int = 4_000_000,
    private val cacheLimitChapters: Int = 5,
    private val loadMixed: (suspend (LegadoCssReader.Chapter) -> OnlineNovelMixedContent.Content)? = null,
) {
    private val directory = chapters.toList()
    private val indices = directory.mapIndexed { index, chapter -> chapter.url to index }.toMap()
    private val lock = Mutex()
    private val cache = LinkedHashMap<String, OnlineNovelMixedContent.Content>(16, 0.75f, true)
    private var cachedChars = 0L
    private var current: Page? = null

    init {
        require(directory.size in 1..10_000)
        require(indices.size == directory.size)
        require(cacheLimitChars in 1..8_000_000)
        require(cacheLimitChapters in 1..20)
    }

    data class Position(val chapterUrl: String, val characterOffset: Int, val blockIndex: Int? = null)
    data class Page(
        val index: Int,
        val count: Int,
        val title: String,
        val text: String,
        val position: Position,
        val blocks: List<OnlineNovelMixedContent.Block> = emptyList(),
        val textOnlyFallback: Boolean = false,
    ) {
        val hasPrevious: Boolean get() = index > 0
        val hasNext: Boolean get() = index + 1 < count
    }

    suspend fun open(index: Int = 0): Page = lock.withLock { openLocked(index, 0) }

    /** Restore by URL instead of index, allowing directory reordering. */
    suspend fun restore(position: Position): Page? = lock.withLock {
        val index = indices[position.chapterUrl] ?: return@withLock null
        openLocked(index, position.characterOffset, position.blockIndex)
    }

    suspend fun snapshot(): Page? = lock.withLock { current }

    suspend fun move(delta: Int): Page? = lock.withLock {
        require(delta == -1 || delta == 1)
        val index = (current ?: return@withLock null).index + delta
        if (index !in directory.indices) return@withLock null
        openLocked(index, 0)
    }

    /** A late scroll event from another chapter must not overwrite the current position. */
    suspend fun updateOffset(chapterUrl: String, offset: Int): Position? = lock.withLock {
        val page = current ?: return@withLock null
        if (page.position.chapterUrl != chapterUrl) return@withLock null
        val position = Position(chapterUrl, offset.coerceIn(0, page.text.length))
        current = page.copy(position = position)
        position
    }

    /** Explicit prefetch: no automatic background traffic or position changes. */
    suspend fun prefetchNext(): Boolean = lock.withLock {
        val next = (current ?: return@withLock false).index + 1
        if (next !in directory.indices) return@withLock false
        textLocked(next)
        true
    }

    private suspend fun openLocked(index: Int, offset: Int, blockIndex: Int? = null): Page {
        require(index in directory.indices)
        val chapter = directory[index]
        val content = textLocked(index)
        currentCoroutineContext().ensureActive()
        return Page(index, directory.size, chapter.title, content.text,
            Position(chapter.url, offset.coerceIn(0, content.text.length),
                blockIndex?.takeIf { content.blocks.getOrNull(it)?.start == offset }), content.blocks,
            content.textOnlyFallback).also { current = it }
    }

    private suspend fun textLocked(index: Int): OnlineNovelMixedContent.Content {
        val chapter = directory[index]
        cache[chapter.url]?.let { return it }
        val content = loadMixed?.invoke(chapter) ?: OnlineNovelMixedContent.plain(loadText(chapter))
        currentCoroutineContext().ensureActive()
        require(content.text.length <= MAX_CHAPTER_CHARS &&
            (content.text.isNotBlank() || content.blocks.any { it is OnlineNovelMixedContent.Block.Image })) {
            "Empty or oversized online chapter"
        }
        val weight = weight(content)
        // Oversized-for-cache chapters can still be read, but are not retained.
        if (weight <= cacheLimitChars) {
            cache[chapter.url] = content
            cachedChars += weight
            val iterator = cache.entries.iterator()
            while (cachedChars > cacheLimitChars || cache.size > cacheLimitChapters) {
                val entry = iterator.next()
                cachedChars -= weight(entry.value)
                iterator.remove()
            }
        }
        return content
    }

    private fun weight(content: OnlineNovelMixedContent.Content): Long =
        content.text.length.toLong() + content.blocks.sumOf {
            if (it is OnlineNovelMixedContent.Block.Image) it.url.length.toLong() else 0L
        }

    companion object {
        private const val MAX_CHAPTER_CHARS = 2_000_000

        fun fromReader(reader: LegadoHttpReader, chapters: List<LegadoCssReader.Chapter>): OnlineNovelSession =
            OnlineNovelSession(chapters, { chapter ->
                val html = reader.content(chapter)
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    LegadoTextExtractor.extract(Jsoup.parseBodyFragment(html).body())
                }
            })
    }
}
