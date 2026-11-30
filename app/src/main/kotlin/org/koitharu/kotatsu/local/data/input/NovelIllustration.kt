package org.koitharu.kotatsu.local.data.input

/** Raster asset with bounded bytes and decoder-reported dimensions. */
internal class NovelIllustration(
    val mime: String,
    val bytes: ByteArray,
    val width: Int,
    val height: Int,
) {
    val extension: String

    init {
        require(bytes.size in 1..MAX_BYTES) { "Invalid illustration byte count" }
        require(width in 1..MAX_SIDE && height in 1..MAX_SIDE &&
            width.toLong() * height <= MAX_PIXELS) { "Invalid illustration dimensions" }
        extension = when (mime) {
            "image/png" -> {
                require(bytes.size >= PNG.size && PNG.indices.all { bytes[it] == PNG[it] }) { "PNG signature mismatch" }
                "png"
            }
            "image/jpeg" -> {
                require(bytes.size >= 4 && bytes[0] == 0xff.toByte() &&
                    bytes[1] == 0xd8.toByte() && bytes[2] == 0xff.toByte()) { "JPEG signature mismatch" }
                "jpg"
            }
            else -> error("Unsupported illustration MIME")
        }
    }

    companion object {
        const val MAX_BYTES = 4 * 1024 * 1024
        private const val MAX_SIDE = 8192
        private const val MAX_PIXELS = 16_000_000L
        private val PNG = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)
    }
}
