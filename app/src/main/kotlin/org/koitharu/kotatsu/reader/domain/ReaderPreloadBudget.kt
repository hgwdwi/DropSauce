package org.koitharu.kotatsu.reader.domain

/** Bounds scheduled background batches; visible loads remain independent. */
internal data class ReaderPreloadBudget(
    val pagesAhead: Int, val forwardStart: Int, val backwardStart: Int, val maxChunk: Int,
) {
    companion object {
        fun forMode(webtoon: Boolean, lowRam: Boolean): ReaderPreloadBudget = when {
            webtoon && lowRam -> ReaderPreloadBudget(2, 1, 1, 2)
            webtoon -> ReaderPreloadBudget(4, 2, 2, 3)
            else -> ReaderPreloadBudget(4, 3, 4, 5)
        }
    }
}
