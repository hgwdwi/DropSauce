package io.github.hgwdwi.tsubakireader.next.reader

/**
 * Keep chapter metadata look-ahead conservative for short chapters while allowing
 * a little more lead time for long chapters. No speculation beyond the immediate
 * next chapter of the first visible page, regardless of viewport size.
 */
internal fun chapterBoundaryLookAhead(pageCount: Int): Int = when {
    pageCount <= 0 -> 0
    pageCount >= 24 -> 4
    pageCount >= 12 -> 3
    else -> minOf(2, pageCount)
}

internal fun shouldWarmNextChapter(
    activeChapterIndex: Int,
    nextChapterIndex: Int,
    lastVisiblePageIndex: Int,
    pageCount: Int,
    nextChapterLocked: Boolean,
): Boolean {
    if (nextChapterLocked || activeChapterIndex < 0 ||
        nextChapterIndex <= activeChapterIndex || nextChapterIndex - activeChapterIndex != 1 ||
        lastVisiblePageIndex !in 0 until pageCount
    ) return false
    return pageCount - lastVisiblePageIndex <= chapterBoundaryLookAhead(pageCount)
}
