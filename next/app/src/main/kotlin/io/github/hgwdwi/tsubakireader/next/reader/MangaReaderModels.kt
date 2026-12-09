package io.github.hgwdwi.tsubakireader.next.reader

import io.github.hgwdwi.tsubakireader.next.source.*
import java.security.MessageDigest

enum class MangaReadingMode(val label: String) {
    VERTICAL("纵向长条"), LTR("横向从左到右"), RTL("横向从右到左")
}

data class MangaReaderSession(
    val source: SourceDescriptor,
    val revision: String,
    val engine: MangaSourceEngine,
    val bookTitle: String,
    val bookKey: String,
    val chapters: List<MangaChapter>,
    val chapterIndex: Int,
    val pages: List<MangaPageRef>
) {
    init {
        require(chapterIndex in chapters.indices)
        require(pages.isNotEmpty() && pages.size <= 2000)
        require(pages.zipWithNext().all { (a, b) -> a.pageNumber < b.pageNumber })
    }
    val chapter get() = chapters[chapterIndex]
    val chapterKey get() = readerKey(source.id, revision, bookKey, chapter.url)
    val progressKey get() = readerKey(source.id, bookKey, chapter.url)
    fun cacheKey(position: Int): String {
        val page = pages[position]
        return readerKey(chapterKey, page.pageNumber.toString(), page.imageUrl)
    }
    fun withChapter(index: Int, refs: List<MangaPageRef>) =
        copy(chapterIndex = index, pages = normalizeReaderPages(refs))
}

fun normalizeReaderPages(refs: List<MangaPageRef>): List<MangaPageRef> {
    require(refs.isNotEmpty() && refs.size <= 2000) { "章节没有图片或页数超过限制" }
    val sorted = refs.sortedBy { it.pageNumber }
    require(sorted.all { it.pageNumber >= 0 && it.imageUrl.isNotBlank() } &&
        sorted.zipWithNext().all { (a, b) -> a.pageNumber < b.pageNumber }) { "页面编号重复或无效" }
    return sorted
}

internal fun readerKey(vararg parts: String): String =
    MessageDigest.getInstance("SHA-256")
        .digest(parts.joinToString("") { "${it.length}:$it" }.encodeToByteArray())
        .joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }

internal fun restorePage(saved: Int, pageCount: Int): Int =
    if (pageCount <= 0) 0 else saved.coerceIn(0, pageCount - 1)

/** Bounded forward prefetch in logical page order, independent of reading direction. */
internal fun prefetchPositions(position: Int, count: Int): List<Int> =
    listOf(position + 1, position + 2).filter { it in 0 until count }
