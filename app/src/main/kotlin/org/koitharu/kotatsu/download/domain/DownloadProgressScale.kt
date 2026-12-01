package org.koitharu.kotatsu.download.domain

/** Equal chapter weighting, fixed scale, independent of the current chapter's page count. */
internal object DownloadProgressScale {
    const val MAX = 10_000

    fun value(totalChapters: Int, currentChapter: Int, totalPages: Int, processedPages: Int): Int {
        if (totalChapters <= 0) return 0
        val chapter = currentChapter.coerceIn(0, totalChapters)
        val fraction = if (totalPages > 0) processedPages.coerceIn(0, totalPages).toDouble() / totalPages else 0.0
        return (((chapter + fraction) / totalChapters) * MAX).toInt().coerceIn(0, MAX)
    }
}
