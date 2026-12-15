package io.github.hgwdwi.tsubakireader.next

import android.graphics.Bitmap
import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.hgwdwi.tsubakireader.next.source.MangaImageDecoder
import io.github.hgwdwi.tsubakireader.next.source.MangaImageFormat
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
    fun tallAvifIsDecodedIntoBoundedVerticalTiles() {
        val bytes = fixture(TALL_AVIF)
        val info = MangaImageDecoder.inspect(bytes)
        assertEquals(MangaImageFormat.AVIF, info.format)
        assertEquals(1024, info.sourceWidth)
        assertEquals(20_000, info.sourceHeight)
        assertTrue(info.requiresTiling)
        assertEquals(2, info.sampleSize)
        assertEquals(5, info.tileCount)

        val first = MangaImageDecoder.decodeRegion(bytes, info, 0)
        try {
            assertEquals(512, first.width)
            assertEquals(2048, first.height)
            assertTrue(first.allocationByteCount <= 2_000_000 * 4)
        } finally {
            first.recycle()
        }

        val last = MangaImageDecoder.decodeRegion(bytes, info, info.tileCount - 1)
        try {
            assertEquals(512, last.width)
            assertEquals(1808, last.height)
            assertTrue(last.allocationByteCount <= 2_000_000 * 4)
        } finally {
            last.recycle()
        }
    }

    private fun fixture(value: String): ByteArray = Base64.decode(value, Base64.DEFAULT)

    private companion object {
        // Small deterministic AV1-in-AVIF fixtures encoded with libaom; kept inline to
        // avoid network access or binary fixture setup during device acceptance.
        const val TINY_AVIF =
            "AAAAIGZ0eXBhdmlmAAAAAGF2aWZtaWYxbWlhZk1BMUIAAAD5bWV0YQAAAAAAAAAvaGRscgAAAAAAAAAAcGljdAAAAAAAAAAAAAAAAFBpY3R1cmVIYW5kbGVyAAAAAA5waXRtAAAAAAABAAAAHmlsb2MAAAAARAAAAQABAAAAAQAAASEAAAASAAAAKGlpbmYAAAAAAAEAAAAaaW5mZQIAAAAAAQAAYXYwMUNvbG9yAAAAAGppcHJwAAAAS2lwY28AAAAUaXNwZQAAAAAAAAAIAAAACAAAABBwaXhpAAAAAAMICAgAAAAMYXYxQ4EADAAAAAATY29scm5jbHgAAgACAAIAAAAAF2lwbWEAAAAAAAAAAQABBAECgwQAAAAabWRhdAoFGAi/bAIyCRAAAAAHx1IMqg=="
        const val LARGE_AVIF =
            "AAAAIGZ0eXBhdmlmAAAAAGF2aWZtaWYxbWlhZk1BMUIAAAD5bWV0YQAAAAAAAAAvaGRscgAAAAAAAAAAcGljdAAAAAAAAAAAAAAAAFBpY3R1cmVIYW5kbGVyAAAAAA5waXRtAAAAAAABAAAAHmlsb2MAAAAARAAAAQABAAAAAQAAASEAAACNAAAAKGlpbmYAAAAAAAEAAAAaaW5mZQIAAAAAAQAAYXYwMUNvbG9yAAAAAGppcHJwAAAAS2lwY28AAAAUaXNwZQAAAAAAABAAAAAQAAAAABBwaXhpAAAAAAMICAgAAAAMYXYxQ4EQDAAAAAATY29scm5jbHgAAgACAAIAAAAAF2lwbWEAAAAAAAAAAQABBAECgwQAAACVbWRhdAoIHC7////6AIAygAEaB4AAAEgAEAAcDHVYennuZBtRHsnf7yy9pE22Y3sjdOK4RZKcLbYcDHVYennuZBtRHsnf7yy9pE22Y3sjdOK4RZKcLbYcDHVYennuZBtRHsnf7yy9pE22Y3sjdOK4RZKcLbYMdVh6ee5kG1Eeyd/vLL2kTbZjeyN04rhFkpwttg=="
        const val TALL_AVIF =
            "AAAAIGZ0eXBhdmlmAAAAAGF2aWZtaWYxbWlhZk1BMUIAAAD5bWV0YQAAAAAAAAAvaGRscgAAAAAAAAAAcGljdAAAAAAAAAAAAAAAAFBpY3R1cmVIYW5kbGVyAAAAAA5waXRtAAAAAAABAAAAHmlsb2MAAAAARAAAAQABAAAAAQAAASEAAAD9AAAAKGlpbmYAAAAAAAEAAAAaaW5mZQIAAAAAAQAAYXYwMUNvbG9yAAAAAGppcHJwAAAAS2lwY28AAAAUaXNwZQAAAAAAAAQAAABOIAAAABBwaXhpAAAAAAMICAgAAAAMYXYxQ4EfDAAAAAATY29scm5jbHgAAgACAAIAAAAAF2lwbWEAAAAAAAAAAQABBAECgwQAAAEFbWRhdAoIH+e/+cP9AEAy8AEP///////AeAAABIABAAAYDHVYennuZBtQo8XKciWMQv09EChHdWo2fBgMdVh6ee5kG1CjxcpyJYxC/T0QKEd1ajZ8GAx1WHp57mQbUKPFynIljEL9PRAoR3VqNnwYDHVYennuZBtQo8XKciWMQv09EChHdWo2fBgMdVh6ee5kG1CjxcpyJYxC/T0QKEd1ajZ8GAx1WHp57mQbUKPFynIljEL9PRAoR3VqNnwYDHVYennuZBtQo8XKciWMQv09EChHdWo2fBgMdVh6ee5kG1CjxcpyJYxC/T0QKEd1ajZ8DHVYennuZBtQo8XKciVqcM4="    }
}
