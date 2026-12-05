package org.koitharu.kotatsu.comic.source

import java.util.Base64
import org.junit.Assert.*
import org.junit.Test

class ComicImageFormatTest {
    private val webp = "RIFF".toByteArray() + byteArrayOf(14, 0, 0, 0) +
        "WEBPVP8L".toByteArray() + byteArrayOf(1, 0, 0, 0, 0x2f, 0)
    private val png = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR4nGP4z8DwHwAFAAH/iZk9HQAAAABJRU5ErkJggg==",
    )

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

    @Test fun rejectsAnimatedWebpFlagAndAnimationChunks() {
        val animatedHeader = "RIFF".toByteArray() + byteArrayOf(22, 0, 0, 0) +
            "WEBPVP8X".toByteArray() + byteArrayOf(10, 0, 0, 0, 2, 0, 0, 0, 0, 0, 0, 0, 0, 0)
        assertFalse(ComicImageFormat.hasSignature("image/webp", animatedHeader))
        val animationChunk = "ANIM".toByteArray() + byteArrayOf(0, 0, 0, 0)
        val withAnimation = (webp + animationChunk).also { it[4] = 22 }
        assertFalse(ComicImageFormat.isValidEncodedFormat("image/webp", withAnimation))
    }
}
