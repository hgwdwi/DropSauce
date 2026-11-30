package org.koitharu.kotatsu.legado

import kotlin.math.roundToInt

/** Approximate location in ordered content blocks, not elapsed time or pixel/word completion. */
internal object OnlineNovelChapterLocation {
    fun fraction(index: Int, count: Int): Float {
        if (count <= 1) return 0f
        return index.coerceIn(0, count - 1).toFloat() / (count - 1)
    }

    fun index(fraction: Float, count: Int): Int {
        if (count <= 1 || !fraction.isFinite()) return 0
        return (fraction.coerceIn(0f, 1f) * (count - 1)).roundToInt().coerceIn(0, count - 1)
    }

    /** Preserve explicit image identity when consecutive images share a text offset. */
    fun anchor(chapterUrl: String, blocks: List<OnlineNovelMixedContent.Block>, index: Int):
        OnlineNovelSession.Position? = blocks.getOrNull(index)?.let {
        OnlineNovelSession.Position(chapterUrl, it.start, index)
    }

    fun restore(blocks: List<OnlineNovelMixedContent.Block>, position: OnlineNovelSession.Position): Int =
        position.blockIndex?.takeIf { blocks.getOrNull(it)?.start == position.characterOffset }
            ?: OnlineNovelMixedContent.indexForOffset(blocks, position.characterOffset)
}
