package org.koitharu.kotatsu.legado

/**
 * Builds nearest-first prefetch targets for the already-authorized current chapter only.
 * [runSequentially] deliberately awaits each load: at most one prefetch request is in flight.
 */
internal object ComicPrefetchPlan {
    const val MAX_DEPTH = 3

    fun indices(
        currentIndex: Int,
        pageCount: Int,
        previousDepth: Int,
        nextDepth: Int,
    ): List<Int> {
        require(pageCount > 0) { "Chapter must contain at least one page" }
        require(currentIndex in 0 until pageCount) { "Current page is outside the chapter" }
        require(previousDepth in 0..MAX_DEPTH) { "Previous depth is outside the supported range" }
        require(nextDepth in 0..MAX_DEPTH) { "Next depth is outside the supported range" }

        val result = ArrayList<Int>(previousDepth + nextDepth)
        for (distance in 1..previousDepth) {
            val target = currentIndex - distance
            if (target >= 0) result += target
        }
        for (distance in 1..nextDepth) {
            val target = currentIndex + distance
            if (target < pageCount) result += target
        }
        return result
    }

    suspend fun runSequentially(
        targets: List<Int>,
        load: suspend (Int) -> Unit,
    ) {
        for (target in targets) load(target)
    }
}
