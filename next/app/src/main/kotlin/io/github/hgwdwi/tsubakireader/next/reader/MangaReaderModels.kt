package io.github.hgwdwi.tsubakireader.next.reader

import io.github.hgwdwi.tsubakireader.next.source.*
import java.security.MessageDigest

enum class MangaReadingMode(val label: String) {
    VERTICAL("纵向长条"),
    WEBTOON("条漫连续"),
    LTR("横向从左到右"),
    RTL("横向从右到左"),
    DOUBLE_LTR("双页从左到右"),
    DOUBLE_RTL("双页从右到左");

    val isDoublePage: Boolean get() = this == DOUBLE_LTR || this == DOUBLE_RTL
    val isRightToLeft: Boolean get() = this == RTL || this == DOUBLE_RTL
}

internal enum class ReaderTapAction { NONE, TOGGLE_CONTROLS, PREVIOUS, NEXT }

/** Physical tap zones map to logical page order; strip readers retain scroll-only navigation. */
internal fun readerTapAction(
    x: Float,
    y: Float,
    mode: MangaReadingMode,
    controlsVisible: Boolean,
    zoom: Float,
    busy: Boolean,
): ReaderTapAction {
    if (busy || !x.isFinite() || !y.isFinite() || x !in 0f..1f || y !in 0f..1f)
        return ReaderTapAction.NONE
    if (x in 0.25f..0.75f && y in 0.25f..0.75f)
        return ReaderTapAction.TOGGLE_CONTROLS
    if (controlsVisible || zoom != 1f || mode == MangaReadingMode.VERTICAL ||
        mode == MangaReadingMode.WEBTOON || y !in 0.1f..0.9f)
        return ReaderTapAction.NONE
    return when {
        x < 0.25f -> if (mode.isRightToLeft) ReaderTapAction.NEXT else ReaderTapAction.PREVIOUS
        x > 0.75f -> if (mode.isRightToLeft) ReaderTapAction.PREVIOUS else ReaderTapAction.NEXT
        else -> ReaderTapAction.NONE
    }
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

/** A double-page reader keeps the cover alone, then pairs subsequent logical pages. */
internal fun spreadCount(pageCount: Int): Int {
    require(pageCount >= 0)
    return if (pageCount == 0) 0 else 1 + pageCount / 2
}

/** Converts the toolbar's page/spread index into a logical source page. */
internal fun logicalPageForSliderIndex(index: Int, pageCount: Int, doublePage: Boolean): Int =
    if (doublePage) firstPageIndexForSpread(index, pageCount) else restorePage(index, pageCount)

internal fun spreadIndexForPage(pageIndex: Int, pageCount: Int): Int {
    require(pageCount >= 0)
    if (pageCount == 0) return 0
    val safe = pageIndex.coerceIn(0, pageCount - 1)
    return if (safe == 0) 0 else 1 + (safe - 1) / 2
}

internal fun firstPageIndexForSpread(spreadIndex: Int, pageCount: Int): Int {
    val count = spreadCount(pageCount)
    if (count == 0) return 0
    val safe = spreadIndex.coerceIn(0, count - 1)
    return if (safe == 0) 0 else 1 + (safe - 1) * 2
}

internal fun spreadPageIndices(spreadIndex: Int, pageCount: Int): List<Int> {
    val count = spreadCount(pageCount)
    if (count == 0) return emptyList()
    val safeSpread = spreadIndex.coerceIn(0, count - 1)
    // The cover is always a single right-hand page.
    if (safeSpread == 0) return listOf(0)
    val first = firstPageIndexForSpread(safeSpread, pageCount)
    if (first !in 0 until pageCount) return emptyList()
    return if (first + 1 < pageCount) listOf(first, first + 1) else listOf(first)
}

/**
 * Report the last page of the final spread to chapter progress, while keeping
 * the reader's position anchored to the first page of the spread.
 * Earlier spreads and single-page modes retain their existing resume semantics.
 */
internal fun chapterProgressPage(position: Int, pageCount: Int, doublePage: Boolean): Int {
    val page = restorePage(position, pageCount)
    if (!doublePage || pageCount <= 0) return page
    val spread = spreadIndexForPage(page, pageCount)
    return if (spread == spreadCount(pageCount) - 1) pageCount - 1
    else firstPageIndexForSpread(spread, pageCount)
}

/** Visual order is left-to-right, while the returned indices remain logical source order. */
internal fun visualSpreadPageIndices(spreadIndex: Int, pageCount: Int, rightToLeft: Boolean): List<Int> {
    val logical = spreadPageIndices(spreadIndex, pageCount)
    return if (rightToLeft && logical.size == 2) logical.reversed() else logical
}

internal fun pageCounterLabel(position: Int, pageCount: Int, doublePage: Boolean): String {
    if (pageCount <= 0) return "0 / 0"
    val safe = restorePage(position, pageCount)
    if (!doublePage) return "${safe + 1} / $pageCount"
    val pages = spreadPageIndices(spreadIndexForPage(safe, pageCount), pageCount)
    return if (pages.size < 2) "${pages.firstOrNull()?.plus(1) ?: 0} / $pageCount"
    else "${pages.first() + 1}–${pages.last() + 1} / $pageCount"
}
