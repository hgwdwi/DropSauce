package org.koitharu.kotatsu.comic.source

import java.util.zip.CRC32

/** Shared encoded image format allowlist for comic transport and persistence, not novel images. */
internal object ComicImageFormat {
    const val ACCEPT = "image/jpeg,image/png,image/webp"
    const val SIGNATURE_BYTES = 21
    const val MAX_ENCODED_BYTES = 16 * 1024 * 1024
    private val png = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)

    fun extension(mime: String): String? = when (mime) {
        "image/jpeg" -> "jpg"
        "image/png" -> "png"
        "image/webp" -> "webp"
        else -> null
    }

    fun mimeForExtension(extension: String): String? = when (extension) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        else -> null
    }

    /** Prefix check for streamed storage audits. Full WebP structure is checked at ingestion. */
    fun hasSignature(mime: String, bytes: ByteArray): Boolean = when (mime) {
        "image/jpeg" -> bytes.size >= 3 && bytes[0] == 0xff.toByte() &&
            bytes[1] == 0xd8.toByte() && bytes[2] == 0xff.toByte()
        "image/png" -> bytes.size >= png.size && png.indices.all { bytes[it] == png[it] }
        "image/webp" -> bytes.size >= SIGNATURE_BYTES && tag(bytes, 0, "RIFF") &&
            tag(bytes, 8, "WEBP") && (tag(bytes, 12, "VP8 ") || tag(bytes, 12, "VP8L") ||
                (tag(bytes, 12, "VP8X") && (bytes[20].toInt() and 0x02) == 0))
        else -> false
    }

    /** Validates the complete bounded JPEG, PNG or static WebP container before caching. */
    fun isValidEncodedFormat(mime: String, bytes: ByteArray): Boolean {
        if (bytes.size !in 1..MAX_ENCODED_BYTES || !hasSignature(mime, bytes)) return false
        return when (mime) {
            "image/jpeg" -> bytes.size >= 4 &&
                bytes[bytes.size - 2] == 0xff.toByte() && bytes.last() == 0xd9.toByte()
            "image/png" -> isValidPng(bytes)
            "image/webp" -> isValidWebp(bytes)
            else -> false
        }
    }

    private fun isValidPng(bytes: ByteArray): Boolean {
        var offset = png.size
        var hasHeader = false
        var hasImageData = false
        while (offset <= bytes.size - 12) {
            val chunkLength = uint32BigEndian(bytes, offset)
            if (chunkLength > Int.MAX_VALUE) return false
            val end = offset.toLong() + 12L + chunkLength
            if (end > bytes.size.toLong()) return false
            val length = chunkLength.toInt()
            val type = String(bytes, offset + 4, 4, Charsets.US_ASCII)
            val crc = CRC32()
            crc.update(bytes, offset + 4, 4 + length)
            val storedCrc = uint32BigEndian(bytes, offset + 8 + length)
            if (crc.value != storedCrc) return false

            when (type) {
                "IHDR" -> {
                    if (hasHeader || offset != png.size || length != 13) return false
                    if (uint32BigEndian(bytes, offset + 8) == 0L ||
                        uint32BigEndian(bytes, offset + 12) == 0L) return false
                    hasHeader = true
                }
                "IDAT" -> {
                    if (!hasHeader) return false
                    hasImageData = true
                }
                "IEND" -> {
                    return hasHeader && hasImageData && length == 0 && end == bytes.size.toLong()
                }
            }
            offset = end.toInt()
        }
        return false
    }

    private fun isValidWebp(bytes: ByteArray): Boolean {
        if (uint32(bytes, 4) + 8L != bytes.size.toLong()) return false
        var offset = 12L
        var images = 0
        while (offset + 8 <= bytes.size) {
            val i = offset.toInt()
            val length = uint32(bytes, i + 4)
            val end = offset + 8 + length
            if (end > bytes.size || end + (length and 1L) > bytes.size) return false
            if (tag(bytes, i, "ANIM") || tag(bytes, i, "ANMF")) return false
            if (tag(bytes, i, "VP8X") && (length != 10L || (bytes[i + 8].toInt() and 2) != 0)) return false
            if (tag(bytes, i, "VP8 ") || tag(bytes, i, "VP8L")) {
                if (length == 0L || ++images > 1) return false
            }
            offset = end + (length and 1L)
        }
        return offset == bytes.size.toLong() && images == 1
    }

    private fun tag(bytes: ByteArray, offset: Int, value: String): Boolean =
        offset >= 0 && offset <= bytes.size - value.length &&
            value.indices.all { bytes[offset + it].toInt() == value[it].code }

    private fun uint32(bytes: ByteArray, offset: Int): Long =
        (0..3).fold(0L) { value, index ->
            value or ((bytes[offset + index].toLong() and 255L) shl (8 * index))
        }

    private fun uint32BigEndian(bytes: ByteArray, offset: Int): Long =
        (0..3).fold(0L) { value, index ->
            (value shl 8) or (bytes[offset + index].toLong() and 255L)
        }
}
