package io.github.hgwdwi.tsubakireader.next

import android.graphics.Color
import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.hgwdwi.tsubakireader.next.source.MangaImageDecoder
import io.github.hgwdwi.tsubakireader.next.source.MangaImageFormat
import org.koitharu.kotatsu.core.image.JxlDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MangaImageDecoderTest {
    @Test
    fun recognizesAndDecodesSmallAvif() {
        val bytes = fixture(TINY_AVIF)
        val info = MangaImageDecoder.inspect(bytes)
        assertEquals(MangaImageFormat.AVIF, info.format)
        assertEquals(8, info.sourceWidth)
        assertEquals(8, info.sourceHeight)
        assertEquals(1, info.sampleSize)

        val bitmap = MangaImageDecoder.decode(bytes)
        try {
            assertEquals(8, bitmap.width)
            assertEquals(8, bitmap.height)
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun downsamplesLargeAvifBeforeAllocatingAndroidBitmap() {
        val bytes = fixture(LARGE_AVIF)
        val info = MangaImageDecoder.inspect(bytes)
        assertEquals(MangaImageFormat.AVIF, info.format)
        assertEquals(4096, info.sourceWidth)
        assertEquals(4096, info.sourceHeight)
        assertEquals(2, info.sampleSize)
        assertTrue(!info.requiresTiling)

        val bitmap = MangaImageDecoder.decode(bytes)
        try {
            assertEquals(2048, bitmap.width)
            assertEquals(2048, bitmap.height)
            assertTrue(bitmap.allocationByteCount <= 2048 * 2048 * 4)
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun tallAvifReturnsBoundedDownsampledBitmapAfterNativeFallback() {
        val bytes = fixture(TALL_AVIF)
        val info = MangaImageDecoder.inspect(bytes)
        assertEquals(MangaImageFormat.AVIF, info.format)
        assertEquals(1024, info.sourceWidth)
        assertEquals(20_000, info.sourceHeight)
        assertTrue(!info.requiresTiling)
        assertEquals(2, info.sampleSize)
        assertEquals(1, info.tileCount)

        val bitmap = MangaImageDecoder.decode(bytes)
        try {
            assertEquals(512, bitmap.width)
            assertEquals(10_000, bitmap.height)
            assertTrue(bitmap.allocationByteCount <= 8_000_000 * 4)
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun decodesBareJxlCodestreamAndPreservesPixels() {
        val bytes = fixture(JXL_CODESTREAM)
        val info = MangaImageDecoder.inspect(bytes)
        assertEquals(MangaImageFormat.JXL, info.format)
        assertEquals(16, info.sourceWidth)
        assertEquals(8, info.sourceHeight)
        assertEquals(1, info.sampleSize)

        val bitmap = MangaImageDecoder.decode(bytes)
        try {
            assertEquals(16, bitmap.width)
            assertEquals(8, bitmap.height)
            assertEquals(Color.RED, bitmap.getPixel(0, 0))
            assertEquals(Color.RED, bitmap.getPixel(7, 7))
            assertEquals(Color.BLUE, bitmap.getPixel(8, 0))
            assertEquals(Color.BLUE, bitmap.getPixel(15, 7))
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun decodesJxlContainerSignatureBox() {
        val bytes = fixture(JXL_CONTAINER)
        val info = MangaImageDecoder.inspect(bytes)
        assertEquals(MangaImageFormat.JXL, info.format)
        assertEquals(16, info.sourceWidth)
        assertEquals(8, info.sourceHeight)

        val bitmap = MangaImageDecoder.decode(bytes)
        try {
            assertEquals(Color.RED, bitmap.getPixel(0, 0))
            assertEquals(Color.BLUE, bitmap.getPixel(15, 7))
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun nativeJxlScanlineDecoderDownsamplesWithoutFullSizeBitmap() {
        val bitmap = JxlDecoder.decodeScaled(fixture(JXL_CODESTREAM), 2)
            ?: error("JXL scaled decode returned null")
        try {
            assertEquals(8, bitmap.width)
            assertEquals(4, bitmap.height)
            assertEquals(Color.RED, bitmap.getPixel(0, 0))
            assertEquals(Color.BLUE, bitmap.getPixel(7, 3))
        } finally {
            bitmap.recycle()
        }
    }

    private fun fixture(value: String): ByteArray = Base64.decode(value, Base64.DEFAULT)

    private companion object {
        // Small deterministic AV1-in-AVIF fixtures encoded with libaom; kept inline to
        // avoid network access or binary fixture setup during device acceptance.
        // Tiny deterministic fixtures from the libjxl Android decoder test corpus.
        const val JXL_CODESTREAM =
            "/wrBQUBxIQgAAQBoAEsYixUA1IiMwegFQgDwpiQD8B8l6N/2B6ME"
        const val JXL_CONTAINER =
            "AAAADEpYTCANCocKAAAAFGZ0eXBqeGwgAAAAAGp4bCAAAAAvanhsY/8KwUFAcSEIAAEAaABLGIsVANSIjMHoBUIA8KYkA/AfJejf9gejBA=="
        const val TINY_AVIF =
            "AAAAIGZ0eXBhdmlmAAAAAGF2aWZtaWYxbWlhZk1BMUIAAAD5bWV0YQAAAAAAAAAvaGRscgAAAAAAAAAAcGljdAAAAAAAAAAAAAAAAFBpY3R1cmVIYW5kbGVyAAAAAA5waXRtAAAAAAABAAAAHmlsb2MAAAAARAAAAQABAAAAAQAAASEAAAASAAAAKGlpbmYAAAAAAAEAAAAaaW5mZQIAAAAAAQAAYXYwMUNvbG9yAAAAAGppcHJwAAAAS2lwY28AAAAUaXNwZQAAAAAAAAAIAAAACAAAABBwaXhpAAAAAAMICAgAAAAMYXYxQ4EADAAAAAATY29scm5jbHgAAgACAAIAAAAAF2lwbWEAAAAAAAAAAQABBAECgwQAAAAabWRhdAoFGAi/bAIyCRAAAAAHx1IMqg=="
        const val LARGE_AVIF =
            "AAAAIGZ0eXBhdmlmAAAAAGF2aWZtaWYxbWlhZk1BMUIAAAD5bWV0YQAAAAAAAAAvaGRscgAAAAAAAAAAcGljdAAAAAAAAAAAAAAAAFBpY3R1cmVIYW5kbGVyAAAAAA5waXRtAAAAAAABAAAAHmlsb2MAAAAARAAAAQABAAAAAQAAASEAAACNAAAAKGlpbmYAAAAAAAEAAAAaaW5mZQIAAAAAAQAAYXYwMUNvbG9yAAAAAGppcHJwAAAAS2lwY28AAAAUaXNwZQAAAAAAABAAAAAQAAAAABBwaXhpAAAAAAMICAgAAAAMYXYxQ4EQDAAAAAATY29scm5jbHgAAgACAAIAAAAAF2lwbWEAAAAAAAAAAQABBAECgwQAAACVbWRhdAoIHC7////6AIAygAEaB4AAAEgAEAAcDHVYennuZBtRHsnf7yy9pE22Y3sjdOK4RZKcLbYcDHVYennuZBtRHsnf7yy9pE22Y3sjdOK4RZKcLbYcDHVYennuZBtRHsnf7yy9pE22Y3sjdOK4RZKcLbYMdVh6ee5kG1Eeyd/vLL2kTbZjeyN04rhFkpwttg=="
        const val TALL_AVIF =
            "AAAAIGZ0eXBhdmlmAAAAAGF2aWZtaWYxbWlhZk1BMUIAAAD5bWV0YQAAAAAAAAAvaGRscgAAAAAAAAAAcGljdAAAAAAAAAAAAAAAAFBpY3R1cmVIYW5kbGVyAAAAAA5waXRtAAAAAAABAAAAHmlsb2MAAAAARAAAAQABAAAAAQAAASEAAAD9AAAAKGlpbmYAAAAAAAEAAAAaaW5mZQIAAAAAAQAAYXYwMUNvbG9yAAAAAGppcHJwAAAAS2lwY28AAAAUaXNwZQAAAAAAAAQAAABOIAAAABBwaXhpAAAAAAMICAgAAAAMYXYxQ4EfDAAAAAATY29scm5jbHgAAgACAAIAAAAAF2lwbWEAAAAAAAAAAQABBAECgwQAAAEFbWRhdAoIH+e/+cP9AEAy8AEP///////AeAAABIABAAAYDHVYennuZBtQo8XKciWMQv09EChHdWo2fBgMdVh6ee5kG1CjxcpyJYxC/T0QKEd1ajZ8GAx1WHp57mQbUKPFynIljEL9PRAoR3VqNnwYDHVYennuZBtQo8XKciWMQv09EChHdWo2fBgMdVh6ee5kG1CjxcpyJYxC/T0QKEd1ajZ8GAx1WHp57mQbUKPFynIljEL9PRAoR3VqNnwYDHVYennuZBtQo8XKciWMQv09EChHdWo2fBgMdVh6ee5kG1CjxcpyJYxC/T0QKEd1ajZ8DHVYennuZBtQo8XKciVqcM4="    }
}
