package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Test

class ComicPageTilePlanTest {

    @Test
    fun longStripIsCoveredExactlyOnceWithoutGapsOrOverlaps() {
        val plan = ComicPageTilePlan.create(512, 10_000)

        assertEquals(1, plan.sampleSize)
        assertEquals(1024, plan.tileHeight)
        assertEquals(10, plan.tiles.size)
        assertEquals(0, plan.tiles.first().top)
        assertEquals(10_000, plan.tiles.last().bottom)
        assertTrue(plan.tiles.all { it.height in 1..plan.tileHeight })
        assertTrue(plan.tiles.zipWithNext().all { (a, b) -> a.bottom == b.top })
    }

    @Test
    fun wideStripUsesPowerOfTwoSamplingAndKeepsTilesBounded() {
        val plan = ComicPageTilePlan.create(8192, 15_000)

        assertEquals(4, plan.sampleSize)
        assertEquals(2048, plan.decodedWidth)
        assertEquals(4096, plan.tileHeight)
        assertEquals(4, plan.tiles.size)
        assertTrue(plan.tiles.all {
            val decodedHeight = (it.height + plan.sampleSize - 1) / plan.sampleSize
            plan.decodedWidth * decodedHeight <= ComicPageTilePlan.MAX_TILE_PIXELS
        })
    }

    @Test
    fun stripDetectionLeavesOrdinaryPortraitPagesOnSingleBitmapPath() {
        assertFalse(ComicPageTilePlan.isLongStrip(1200, 5000))
        assertFalse(ComicPageTilePlan.isLongStrip(1200, 8192))
        assertTrue(ComicPageTilePlan.isLongStrip(1200, 9000))
        assertTrue(ComicPageTilePlan.isLongStrip(600, 30_000))
    }

    @Test
    fun sampleSizeForFitUsesPowerOfTwoAndBoundsBothAxes() {
        assertEquals(1, ComicPageTilePlan.sampleSizeForFit(1600, 1200, 2048))
        assertEquals(2, ComicPageTilePlan.sampleSizeForFit(3201, 1200, 2048))
        assertEquals(8, ComicPageTilePlan.sampleSizeForFit(1000, 16_001, 2048))
    }

    @Test
    fun rejectsUnsafeDimensionsAndExcessiveTileCount() {
        for ((width, height) in listOf(
            0 to 100,
            8193 to 100,
            100 to 65_537,
            8192 to 16_000,
            1 to 65_537,
        )) {
            assertTrue(runCatching { ComicPageTilePlan.create(width, height) }.isFailure)
        }
    }
}
