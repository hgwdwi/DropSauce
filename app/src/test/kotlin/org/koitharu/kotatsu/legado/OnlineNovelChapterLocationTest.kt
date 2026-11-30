package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Test

class OnlineNovelChapterLocationTest {
    @Test fun endpointsAndIntermediatePositionsAreBounded() {
        assertEquals(0, OnlineNovelChapterLocation.index(-1f, 11))
        assertEquals(10, OnlineNovelChapterLocation.index(2f, 11))
        assertEquals(5, OnlineNovelChapterLocation.index(.5f, 11))
        assertEquals(0f, OnlineNovelChapterLocation.fraction(-2, 11), 0f)
        assertEquals(1f, OnlineNovelChapterLocation.fraction(100, 11), 0f)
        assertEquals(.5f, OnlineNovelChapterLocation.fraction(5, 11), 0f)
    }

    @Test fun singleEmptyAndNonFiniteInputsAreSafe() {
        assertEquals(0, OnlineNovelChapterLocation.index(.5f, 0))
        assertEquals(0, OnlineNovelChapterLocation.index(1f, 1))
        assertEquals(0, OnlineNovelChapterLocation.index(Float.NaN, 3))
        assertEquals(0f, OnlineNovelChapterLocation.fraction(0, 1), 0f)
        assertNull(OnlineNovelChapterLocation.anchor("chapter", emptyList(), 0))
    }

    @Test fun mixedBlocksWithSharedOffsetKeepTheirOwnIdentity() {
        val blocks = listOf(
            OnlineNovelMixedContent.Block.Text(0, "text"),
            OnlineNovelMixedContent.Block.Image(4, "first"),
            OnlineNovelMixedContent.Block.Image(4, "second"),
            OnlineNovelMixedContent.Block.Text(4, "more"),
        )
        val anchor = requireNotNull(OnlineNovelChapterLocation.anchor("chapter", blocks, 2))
        assertEquals(4, anchor.characterOffset)
        assertEquals(2, anchor.blockIndex)
        assertEquals(2, OnlineNovelChapterLocation.restore(blocks, anchor))
        assertEquals(1, OnlineNovelChapterLocation.restore(blocks, anchor.copy(blockIndex = 99)))
        assertNull(OnlineNovelChapterLocation.anchor("chapter", blocks, 4))
    }
}
