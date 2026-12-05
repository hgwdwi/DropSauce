package org.koitharu.kotatsu.legado

import org.koitharu.kotatsu.comic.source.ComicImageFormat

/** Validated encoded JPEG/PNG/static WebP page. Dimensions are checked before any pixel allocation. */
internal class ComicPageAsset(
    val mime: String,
    val bytes: ByteArray,
    val width: Int,
    val height: Int,
) {
    init {
        require(bytes.size in 1..MAX_BYTES) { "Comic page exceeds the encoded-byte limit" }
        require(width in 1..MAX_WIDTH && height in 1..MAX_HEIGHT &&
            width.toLong() * height.toLong() <= MAX_PIXELS) {
            "Comic page dimensions exceed the safe region-decoding limits"
        }
        require(ComicImageFormat.isValidEncodedFormat(mime, bytes) &&
            (mime != "image/jpeg" || bytes.size >= 4)) {
            "Comic page MIME signature or structure mismatch"
        }
    }

    companion object {
        const val MAX_BYTES = ComicImageFormat.MAX_ENCODED_BYTES
        const val MAX_WIDTH = 8192
        const val MAX_HEIGHT = 65_536
        const val MAX_PIXELS = 128_000_000L

        fun fromBytes(mime: String, bytes: ByteArray): ComicPageAsset {
            require(bytes.size in 1..MAX_BYTES) { "Comic page exceeds the encoded-byte limit" }
            val bounds = androidIllustrationBounds(bytes)
            require(bounds.mime == mime && bounds.width > 0 && bounds.height > 0) {
                "Comic page MIME or dimensions are invalid"
            }
            return ComicPageAsset(mime, bytes, bounds.width, bounds.height)
        }
    }
}
