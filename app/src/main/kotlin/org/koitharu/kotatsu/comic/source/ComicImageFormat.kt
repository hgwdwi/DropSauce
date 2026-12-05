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
            "image/jpeg" -> isValidJpeg(bytes)
            "image/png" -> isValidPng(bytes)
            "image/webp" -> isValidWebp(bytes)
            else -> false
        }
    }

    /**
     * Validates JPEG marker and segment boundaries, including at least one frame and scan.
     * Entropy bytes are checked for correct byte-stuffing and restart-marker placement.
     */
    private fun isValidJpeg(bytes: ByteArray): Boolean {
        if (bytes.size < 4 || bytes[bytes.size - 2] != 0xff.toByte() || bytes.last() != 0xd9.toByte()) {
            return false
        }

        var offset = 2
        var hasFrame = false
        var hasScan = false
        while (offset < bytes.size) {
            if (bytes[offset] != 0xff.toByte()) return false
            while (offset < bytes.size && bytes[offset] == 0xff.toByte()) offset++
            if (offset >= bytes.size) return false

            val marker = bytes[offset].toInt() and 0xff
            offset++
            when {
                marker == 0xd9 -> return hasFrame && hasScan && offset == bytes.size
                marker == 0xd8 || marker == 0x00 || marker in 0xd0..0xd7 -> return false
                marker == 0x01 -> continue
            }

            if (offset > bytes.size - 2) return false
            val segmentLength = uint16BigEndian(bytes, offset)
            if (segmentLength < 2 || segmentLength > bytes.size - offset) return false
            val payloadOffset = offset + 2
            val segmentEnd = offset + segmentLength

            if (isSofMarker(marker)) {
                if (hasFrame || segmentLength < 8) return false
                val height = uint16BigEndian(bytes, payloadOffset + 1)
                val width = uint16BigEndian(bytes, payloadOffset + 3)
                val components = bytes[payloadOffset + 5].toInt() and 0xff
                if (width == 0 || height == 0 || components == 0 ||
                    segmentLength != 8 + 3 * components) return false
                hasFrame = true
            }

            if (marker == 0xda) {
                if (!hasFrame || segmentLength < 6) return false
                val components = bytes[payloadOffset].toInt() and 0xff
                if (components == 0 || segmentLength != 6 + 2 * components) return false
                hasScan = true
                offset = nextJpegMarkerOffset(bytes, segmentEnd)
                if (offset < 0) return false
            } else {
                offset = segmentEnd
            }
        }
        return false
    }

    private fun nextJpegMarkerOffset(bytes: ByteArray, start: Int): Int {
        var offset = start
        var hasEntropyData = false
        while (offset < bytes.size) {
            if (bytes[offset] != 0xff.toByte()) {
                hasEntropyData = true
                offset++
                continue
            }

            val markerStart = offset
            offset++
            if (offset >= bytes.size) return -1
            while (offset < bytes.size && bytes[offset] == 0xff.toByte()) offset++
            if (offset >= bytes.size) return -1
            val marker = bytes[offset].toInt() and 0xff
            when {
                marker == 0x00 -> {
                    hasEntropyData = true
                    offset++
                }
                marker in 0xd0..0xd7 -> offset++
                else -> return if (hasEntropyData) markerStart else -1
            }
        }
        return -1
    }

    private fun isSofMarker(marker: Int): Boolean =
        marker in 0xc0..0xc3 || marker in 0xc5..0xc7 ||
            marker in 0xc9..0xcb || marker in 0xcd..0xcf

    private fun uint16BigEndian(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xff) shl 8) or (bytes[offset + 1].toInt() and 0xff)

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
        var hasExtendedHeader = false
        var hasAlphaChunk = false
        while (offset + 8 <= bytes.size) {
            val i = offset.toInt()
            val length = uint32(bytes, i + 4)
            val data = i + 8
            val end = offset + 8 + length
            val paddedEnd = end + (length and 1L)
            if (end > bytes.size || paddedEnd > bytes.size) return false
            if (tag(bytes, i, "ANIM") || tag(bytes, i, "ANMF")) return false

            when {
                tag(bytes, i, "VP8X") -> {
                    // The extended header is optional, but when present it must be the first chunk.
                    if (offset != 12L || hasExtendedHeader || length != 10L) return false
                    val flags = bytes[data].toInt() and 0xff
                    // Reserved bits and the animation feature bit must be clear.
                    if ((flags and 0xc3) != 0) return false
                    if (bytes[data + 1].toInt() != 0 ||
                        bytes[data + 2].toInt() != 0 ||
                        bytes[data + 3].toInt() != 0) return false
                    hasExtendedHeader = true
                }
                tag(bytes, i, "ALPH") -> {
                    if (!hasExtendedHeader || length == 0L || hasAlphaChunk) return false
                    hasAlphaChunk = true
                }
                tag(bytes, i, "VP8 ") -> {
                    // A lossy key frame needs the 10-byte frame header and the VP8 start code.
                    if (length < 10L || ++images > 1) return false
                    val frameTag = bytes[data].toInt() and 0xff
                    if ((frameTag and 0x01) != 0 || ((frameTag shr 1) and 0x07) > 3 ||
                        (frameTag and 0x10) == 0) return false
                    if (bytes[data + 3] != 0x9d.toByte() ||
                        bytes[data + 4] != 0x01.toByte() ||
                        bytes[data + 5] != 0x2a.toByte()) return false
                    val width = (bytes[data + 6].toInt() and 0xff) or
                        ((bytes[data + 7].toInt() and 0x3f) shl 8)
                    val height = (bytes[data + 8].toInt() and 0xff) or
                        ((bytes[data + 9].toInt() and 0x3f) shl 8)
                    if (width == 0 || height == 0) return false
                }
                tag(bytes, i, "VP8L") -> {
                    // VP8L starts with 0x2f, then a 32-bit packed dimension/version header,
                    // followed by at least one byte of lossless bitstream data.
                    if (length < 6L || ++images > 1 || bytes[data] != 0x2f.toByte()) return false
                    val header = uint32(bytes, data + 1)
                    if ((header shr 29) != 0L) return false
                    if (hasAlphaChunk) return false
                }
                tag(bytes, i, "ICCP") || tag(bytes, i, "EXIF") || tag(bytes, i, "XMP ") -> {
                    if (!hasExtendedHeader || length == 0L) return false
                }
            }
            offset = paddedEnd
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
