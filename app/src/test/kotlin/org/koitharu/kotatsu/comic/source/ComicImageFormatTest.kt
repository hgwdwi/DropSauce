package org.koitharu.kotatsu.comic.source

import org.junit.Assert.*
import org.junit.Test

class ComicImageFormatTest {
    private val webp = "RIFF".toByteArray() + byteArrayOf(14, 0, 0, 0) +
        "WEBPVP8L".toByteArray() + byteArrayOf(1, 0, 0, 0, 0x2f, 0)

    @Test fun acceptsStaticWebpContainerAndPreservesExtension() {
        assertTrue(ComicImageFormat.isValidEncodedFormat("image/webp", webp))
        assertEquals("webp", ComicImageFormat.extension("image/webp"))
        assertEquals("image/webp", ComicImageFormat.mimeForExtension("webp"))
    }

    @Test fun rejectsTruncationAndMimeMismatch() {
        assertFalse(ComicImageFormat.isValidEncodedFormat("image/webp", webp.copyOf(webp.size - 1)))
        assertFalse(ComicImageFormat.isValidEncodedFormat("image/png", webp))
        assertFalse(ComicImageFormat.isValidEncodedFormat("image/webp", webp + byteArrayOf(0)))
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
