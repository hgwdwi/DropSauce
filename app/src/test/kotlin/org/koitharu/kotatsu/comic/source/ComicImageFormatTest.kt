package org.koitharu.kotatsu.comic.source

import java.util.Base64
import org.junit.Assert.*
import org.junit.Test

class ComicImageFormatTest {
    // Real 1x1 lossless WebP fixture; the previous one-byte VP8L payload was not a valid image.
    private val webp = Base64.getDecoder().decode(
        "UklGRhwAAABXRUJQVlA4TA8AAAAvAAAAAAcQ/Y/+ByKi/wEA",
    )
    private val jpeg = byteArrayOf(
        0xff.toByte(), 0xd8.toByte(),
        0xff.toByte(), 0xc0.toByte(), 0x00, 0x0b, 0x08, 0x00, 0x01, 0x00, 0x01,
        0x01, 0x01, 0x11, 0x00,
        0xff.toByte(), 0xda.toByte(), 0x00, 0x08, 0x01, 0x01, 0x00, 0x00, 0x3f, 0x00,
        0x11, 0xff.toByte(), 0xd9.toByte(),
    )
    private val png = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR4nGP4z8DwHwAFAAH/iZk9HQAAAABJRU5ErkJggg==",
    )

    @Test fun validatesJpegFrameAndScanSegmentsBeforeAcceptingImage() {
        assertTrue(ComicImageFormat.isValidEncodedFormat("image/jpeg", jpeg))
        assertFalse(ComicImageFormat.isValidEncodedFormat(
            "image/jpeg", byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 0xd9.toByte()),
        ))
        assertFalse(ComicImageFormat.isValidEncodedFormat("image/jpeg", jpeg.copyOf(jpeg.size - 2)))
        val corruptSegmentLength = jpeg.copyOf().also {
            it[4] = 0x7f
            it[5] = 0xff.toByte()
        }
        assertFalse(ComicImageFormat.isValidEncodedFormat("image/jpeg", corruptSegmentLength))
    }

    @Test fun acceptsStaticWebpContainerAndPreservesExtension() {
        assertTrue(ComicImageFormat.isValidEncodedFormat("image/webp", webp))
        assertEquals("webp", ComicImageFormat.extension("image/webp"))
        assertEquals("image/webp", ComicImageFormat.mimeForExtension("webp"))
    }

    @Test fun validatesPngChunksAndCrcBeforeAcceptingTheImage() {
        assertTrue(ComicImageFormat.isValidEncodedFormat("image/png", png))
        assertFalse(ComicImageFormat.isValidEncodedFormat("image/png", png.copyOf(png.size - 8)))
        val corrupt = png.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
        assertFalse(ComicImageFormat.isValidEncodedFormat("image/png", corrupt))
    }

    @Test fun rejectsTruncationAndMimeMismatch() {
        assertFalse(ComicImageFormat.isValidEncodedFormat("image/webp", webp.copyOf(webp.size - 1)))
        assertFalse(ComicImageFormat.isValidEncodedFormat("image/png", webp))
        assertFalse(ComicImageFormat.isValidEncodedFormat("image/webp", webp + byteArrayOf(0)))
    }

    @Test fun rejectsIncompleteOrMalformedVp8lBitstreams() {
        val incomplete = "RIFF".toByteArray() + byteArrayOf(14, 0, 0, 0) +
            "WEBPVP8L".toByteArray() + byteArrayOf(1, 0, 0, 0, 0x2f, 0)
        assertFalse(ComicImageFormat.isValidEncodedFormat("image/webp", incomplete))

        val badSignature = webp.copyOf().also { it[20] = 0 }
        assertFalse(ComicImageFormat.isValidEncodedFormat("image/webp", badSignature))

        val badVersion = webp.copyOf().also { it[24] = 0x20 }
        assertFalse(ComicImageFormat.isValidEncodedFormat("image/webp", badVersion))
    }

    @Test fun rejectsLossyWebpChunksWithoutACompleteVp8KeyFrameHeader() {
        val truncatedVp8 = "RIFF".toByteArray() + byteArrayOf(14, 0, 0, 0) +
            "WEBPVP8 ".toByteArray() + byteArrayOf(1, 0, 0, 0, 0, 0)
        assertFalse(ComicImageFormat.isValidEncodedFormat("image/webp", truncatedVp8))
    }

    @Test fun rejectsAnimatedWebpFlagAndAnimationChunks() {
        val animatedHeader = "RIFF".toByteArray() + byteArrayOf(22, 0, 0, 0) +
            "WEBPVP8X".toByteArray() + byteArrayOf(10, 0, 0, 0, 2, 0, 0, 0, 0, 0, 0, 0, 0, 0)
        assertFalse(ComicImageFormat.hasSignature("image/webp", animatedHeader))
        val animationChunk = "ANIM".toByteArray() + byteArrayOf(0, 0, 0, 0)
        val withAnimation = (webp + animationChunk).also { it[4] = 22 }
        assertFalse(ComicImageFormat.isValidEncodedFormat("image/webp", withAnimation))
    }
}
