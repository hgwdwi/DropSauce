package org.koitharu.kotatsu.legado

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream

/** Verifies actual Android BitmapRegionDecoder output for a tall source image. */
@RunWith(AndroidJUnit4::class)
class ComicPageTileDecoderInstrumentedTest {

    @Test
    @Suppress("DEPRECATION")
    fun longStaticWebpIsDecodedAsBoundedRegions() = runBlocking {
        val source = Bitmap.createBitmap(128, 9000, Bitmap.Config.ARGB_8888)
        try {
            source.eraseColor(Color.BLUE)
            val output = ByteArrayOutputStream()
            assertTrue(source.compress(Bitmap.CompressFormat.WEBP, 100, output))
            val asset = ComicPageAsset.fromBytes("image/webp", output.toByteArray())
            val preview = MangaWorkshopOnline.decodePagePreview(asset)
            assertTrue(preview is MangaWorkshopOnline.PagePreview.TiledPage)
            val plan = (preview as MangaWorkshopOnline.PagePreview.TiledPage).plan
            assertEquals(9, plan.tiles.size)
            for (index in listOf(0, 4, plan.tiles.lastIndex)) {
                val tile = plan.tiles[index]
                val decoded = MangaWorkshopOnline.decodePageTile(asset, plan, tile)
                try {
                    assertEquals(128, decoded.width)
                    assertEquals(tile.height, decoded.height)
                    assertTrue(decoded.allocationByteCount <= 10 * 1024 * 1024)
                } finally {
                    decoded.recycle()
                }
            }
        } finally {
            source.recycle()
        }
    }

    @Test
    fun longPngIsDecodedAsIndependentBoundedRegions() = runBlocking {
        val width = 256
        val height = 9_000
        val source = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            val pixels = IntArray(width * height) { offset ->
                val y = offset / width
                Color.rgb(y and 0xff, (y ushr 8) and 0xff, 64)
            }
            source.setPixels(pixels, 0, width, 0, 0, width, height)
            val output = ByteArrayOutputStream()
            assertTrue(source.compress(Bitmap.CompressFormat.PNG, 100, output))

            val asset = ComicPageAsset.fromBytes("image/png", output.toByteArray())
            val plan = ComicPageTilePlan.create(asset.width, asset.height)
            assertEquals(9, plan.tiles.size)

            for (index in listOf(0, 4, plan.tiles.lastIndex)) {
                val tile = plan.tiles[index]
                val decoded = MangaWorkshopOnline.decodePageTile(asset, plan, tile)
                try {
                    assertTrue(decoded.width <= ComicPageTilePlan.MAX_TILE_WIDTH)
                    assertTrue(decoded.height <= ComicPageTilePlan.MAX_TILE_HEIGHT)
                    assertTrue(decoded.allocationByteCount <= 10 * 1024 * 1024)
                    assertEquals(source.getPixel(0, tile.top), decoded.getPixel(0, 0))
                    assertEquals(
                        source.getPixel(0, tile.bottom - 1),
                        decoded.getPixel(0, decoded.height - 1),
                    )
                } finally {
                    if (!decoded.isRecycled) decoded.recycle()
                }
            }
        } finally {
            if (!source.isRecycled) source.recycle()
        }
    }
}
