package org.koitharu.kotatsu.legado

/** Resolves an adjacent chapter in the source-provided directory order. */
internal object ComicChapterNavigation {

    /**
     * Returns the adjacent chapter index, or null at the beginning/end of the source directory.
     * Direction -1 means the preceding directory entry; +1 means the following entry.
     */
    fun targetChapterIndex(
        currentChapterIndex: Int,
        chapterCount: Int,
        direction: Int,
    ): Int? {
        require(chapterCount > 0) { "A work must contain at least one chapter" }
        require(currentChapterIndex in 0 until chapterCount) {
            "Current chapter is outside the source directory"
        }
        require(direction == -1 || direction == 1) { "Chapter direction must be -1 or +1" }
        return (currentChapterIndex + direction).takeIf { it in 0 until chapterCount }
    }
}
