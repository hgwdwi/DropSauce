package org.koitharu.kotatsu.legado

/** Validated encoded JPEG/PNG page. Dimensions are checked before any pixel allocation. */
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
        when (mime) {
            "image/png" -> require(bytes.size >= PNG.size && PNG.indices.all { bytes[it] == PNG[it] }) {
                "PNG signature mismatch"
            }
            "image/jpeg" -> require(bytes.size >= 4 && bytes[0] == 0xff.toByte() &&
                bytes[1] == 0xd8.toByte() && bytes[2] == 0xff.toByte()) {
                "JPEG signature mismatch"
            }
            else -> error("Unsupported comic page MIME type")
        }
    }

    companion object {
        const val MAX_BYTES = 16 * 1024 * 1024
        const val MAX_WIDTH = 8192
        const val MAX_HEIGHT = 65_536
        const val MAX_PIXELS = 128_000_000L
        private val PNG = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)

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
