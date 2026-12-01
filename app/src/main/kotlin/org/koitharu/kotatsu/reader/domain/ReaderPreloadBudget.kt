package org.koitharu.kotatsu.reader.domain

/** Network conditions relevant to background page downloads. */
internal enum class ReaderPreloadNetwork {
    OFFLINE,
    RESTRICTED,
    METERED,
    UNMETERED,
}

/** Bounds scheduled background batches; visible loads remain independent. */
internal data class ReaderPreloadBudget(
    val pagesAhead: Int,
    val forwardStart: Int,
    val backwardStart: Int,
    val maxChunk: Int,
    val pagesBehind: Int = 1,
    val allowFullChapterPrefetch: Boolean = true,
    val allowNextChapterPrefetch: Boolean = true,
) {
    companion object {
        fun forMode(
            webtoon: Boolean,
            lowRam: Boolean,
            network: ReaderPreloadNetwork = ReaderPreloadNetwork.UNMETERED,
        ): ReaderPreloadBudget = when (network) {
            ReaderPreloadNetwork.OFFLINE ->
                ReaderPreloadBudget(0, 1, 1, 1, pagesBehind = 0, allowFullChapterPrefetch = false, allowNextChapterPrefetch = false)

            ReaderPreloadNetwork.RESTRICTED ->
                ReaderPreloadBudget(1, 1, 1, 1, pagesBehind = 0, allowFullChapterPrefetch = false, allowNextChapterPrefetch = false)

            ReaderPreloadNetwork.METERED -> when {
                webtoon && lowRam -> ReaderPreloadBudget(2, 1, 1, 1)
                webtoon -> ReaderPreloadBudget(2, 1, 1, 2)
                else -> ReaderPreloadBudget(3, 2, 2, 3)
            }

            ReaderPreloadNetwork.UNMETERED -> when {
                webtoon && lowRam -> ReaderPreloadBudget(2, 1, 1, 2)
                webtoon -> ReaderPreloadBudget(4, 2, 2, 3)
                else -> ReaderPreloadBudget(4, 3, 4, 5)
            }
        }
    }
}
