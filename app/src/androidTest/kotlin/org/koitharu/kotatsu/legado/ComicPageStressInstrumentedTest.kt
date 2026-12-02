package org.koitharu.kotatsu.legado

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream

/** Repeatedly exercises real Android region decoding and explicit bitmap ownership release. */
@RunWith(AndroidJUnit4::class)
class ComicPageStressInstrumentedTest {

    @Test
    fun longStripUsesTilePathAndReleasesEveryBitmapAcrossRepeatedScrollCycles() = runBlocking {
        val source = createStripFixture()
        try {
            val asset = ComicPageAsset.fromBytes("image/png", source.second)
            val preview = MangaWorkshopOnline.decodePagePreview(asset, maxSide = 2048)

            assertTrue(preview is MangaWorkshopOnline.PagePreview.TiledPage)
            assertFalse(preview is MangaWorkshopOnline.PagePreview.BitmapPage)
            val tiled = preview as MangaWorkshopOnline.PagePreview.TiledPage
            assertEquals(9, tiled.plan.tiles.size)

            var decodedCount = 0
            repeat(12) {
                for (tile in tiled.plan.tiles) {
                    val bitmap = MangaWorkshopOnline.decodePageTile(asset, tiled.plan, tile)
                    try {
                        assertTrue(bitmap.width <= ComicPageTilePlan.MAX_TILE_WIDTH)
                        assertTrue(bitmap.height <= ComicPageTilePlan.MAX_TILE_HEIGHT)
                        assertTrue(bitmap.allocationByteCount <= 10 * 1024 * 1024)
                        assertEquals(source.first.getPixel(0, tile.top), bitmap.getPixel(0, 0))
                        assertEquals(
                            source.first.getPixel(0, tile.bottom - 1),
                            bitmap.getPixel(0, bitmap.height - 1),
                        )
                    } finally {
                        if (!bitmap.isRecycled) bitmap.recycle()
                    }
                    assertTrue("tile bitmap $decodedCount was not recycled", bitmap.isRecycled)
                    decodedCount++
                }
            }

            assertEquals(108, decodedCount)
            assertEquals(asset.bytes.size.toLong(), tiled.cacheWeight)
        } finally {
            if (!source.first.isRecycled) source.first.recycle()
        }
    }

    @Test
    fun ordinaryPageKeepsSingleSampledBitmapPath() = runBlocking {
        val source = Bitmap.createBitmap(256, 1_600, Bitmap.Config.ARGB_8888)
        try {
            source.eraseColor(Color.MAGENTA)
            val output = ByteArrayOutputStream()
            assertTrue(source.compress(Bitmap.CompressFormat.PNG, 100, output))
            val asset = ComicPageAsset.fromBytes("image/png", output.toByteArray())

            val preview = MangaWorkshopOnline.decodePagePreview(asset, maxSide = 2048)

            assertTrue(preview is MangaWorkshopOnline.PagePreview.BitmapPage)
            val bitmap = (preview as MangaWorkshopOnline.PagePreview.BitmapPage).image.bitmap
            try {
                assertEquals(256, bitmap.width)
                assertEquals(1_600, bitmap.height)
                assertEquals(Color.MAGENTA, bitmap.getPixel(0, 0))
                assertTrue(bitmap.allocationByteCount <= 2048 * 2048 * 4)
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
            }
            assertTrue(bitmap.isRecycled)
        } finally {
            if (!source.isRecycled) source.recycle()
        }
    }

    private fun createStripFixture(): Pair<Bitmap, ByteArray> {
        val width = 256
        val height = 9_000
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(width * height) { offset ->
            val y = offset / width
            Color.rgb(y and 0xff, (y ushr 8) and 0xff, 64)
        }
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
        val output = ByteArrayOutputStream()
        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
        return bitmap to output.toByteArray()
    }
}
