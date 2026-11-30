package org.koitharu.kotatsu.legado

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.koitharu.kotatsu.local.data.input.NovelIllustration
import java.io.ByteArrayOutputStream

/** Runs against Android's actual BitmapFactory rather than an injected JVM stub. */
@RunWith(AndroidJUnit4::class)
class IllustrationDecoderInstrumentedTest {

    @Test
    fun pngBoundsAndAssetAreValid() {
        val bytes = raster(Bitmap.CompressFormat.PNG)
        val bounds = androidIllustrationBounds(bytes)
        assertEquals("image/png", bounds.mime)
        assertEquals(37, bounds.width)
        assertEquals(23, bounds.height)
        val asset = NovelIllustration("image/png", bytes, bounds.width, bounds.height)
        assertEquals("png", asset.extension)
    }

    @Test
    fun jpegBoundsAndAssetAreValid() {
        val bytes = raster(Bitmap.CompressFormat.JPEG)
        val bounds = androidIllustrationBounds(bytes)
        assertEquals("image/jpeg", bounds.mime)
        assertEquals(37, bounds.width)
        assertEquals(23, bounds.height)
        val asset = NovelIllustration("image/jpeg", bytes, bounds.width, bounds.height)
        assertEquals("jpg", asset.extension)
    }

    @Test
    fun htmlIsNotRecognizedAsRaster() {
        val bounds = androidIllustrationBounds("<html>Not an image</html>".toByteArray())
        assertNull(bounds.mime)
        assertTrue(bounds.width <= 0 || bounds.height <= 0)
    }

    @Test
    fun invalidPngSignatureOnlyHasNoUsableDimensions() {
        val bytes = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)
        val bounds = androidIllustrationBounds(bytes)
        assertTrue(bounds.width <= 0 || bounds.height <= 0)
    }

    private fun raster(format: Bitmap.CompressFormat): ByteArray {
        val bitmap = Bitmap.createBitmap(37, 23, Bitmap.Config.ARGB_8888)
        return try {
            bitmap.eraseColor(Color.BLUE)
            val out = ByteArrayOutputStream()
            assertTrue(bitmap.compress(format, 90, out))
            out.toByteArray()
        } finally {
            bitmap.recycle()
        }
    }
}
