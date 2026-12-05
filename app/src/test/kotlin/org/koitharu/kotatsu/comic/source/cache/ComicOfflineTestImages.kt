package org.koitharu.kotatsu.comic.source.cache

import java.io.ByteArrayOutputStream
import java.util.Base64

/** Small deterministic encoded images for offline persistence tests; no Android decoder is involved. */
internal object ComicOfflineTestImages {
    private val pngBytes = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR4nGP4z8DwHwAFAAH/iZk9HQAAAABJRU5ErkJggg==",
    )

    private val jpegTemplate = Base64.getDecoder().decode(
        "/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAAgGBgcGBQgHBwcJCQgKDBQNDAsLDBkSEw8UHRofHh0aHBwgJC4nICIsIxwcKDcpLDAxNDQ0Hyc5PTgyPC4zNDL/wAALCAABAAEBAREA/8QAFAABAAAAAAAAAAAAAAAAAAAAAP/EABQQAQAAAAAAAAAAAAAAAAAAAAD/2gAIAQEAAD8AP//Z",
    )

    fun jpeg(seed: Int): ByteArray {
        require(seed in 0..254)
        // Preserve the JFIF APP0 segment immediately after SOI, then add a one-byte COM
        // segment so deterministic variants remain valid and have identical encoded lengths.
        return ByteArray(jpegTemplate.size + 5).also { result ->
            jpegTemplate.copyInto(result, endIndex = 20)
            result[20] = 0xff.toByte()
            result[21] = 0xfe.toByte()
            result[22] = 0
            result[23] = 3
            result[24] = seed.toByte()
            jpegTemplate.copyInto(result, destinationOffset = 25, startIndex = 20)
        }
    }

    fun png(): ByteArray = pngBytes.copyOf()

    fun webp(): ByteArray = Base64.getDecoder().decode(
        "UklGRhwAAABXRUJQVlA4TA8AAAAvAAAAAAcQ/Y/+ByKi/wEA",
    )

    /** Adds ignored COM segments before the image frame to create a large, structurally valid JPEG container. */
    fun largeJpeg(size: Int, seed: Int): ByteArray {
        val base = jpeg(seed)
        require(size >= base.size)
        val extraBytes = size - base.size
        if (extraBytes == 0) return base
        require(extraBytes >= 4)

        // JPEG marker segments have a 16-bit length, including their two-byte length field.
        // Split the padding evenly so every COM segment stays within the format limit.
        val maxSegmentBytes = 65_537
        val segmentCount = (extraBytes + maxSegmentBytes - 1) / maxSegmentBytes
        val output = ByteArrayOutputStream(size)
        // Keep the JFIF APP0 segment immediately after SOI; insert padding comments after it.
        output.write(base, 0, 20)
        var remaining = extraBytes
        repeat(segmentCount) { index ->
            val segmentBytes = (remaining + segmentCount - index - 1) / (segmentCount - index)
            val payloadSize = segmentBytes - 4
            require(payloadSize in 0..65_533)
            output.write(0xff)
            output.write(0xfe) // COM marker; decoders ignore its payload.
            val segmentLength = payloadSize + 2
            output.write((segmentLength ushr 8) and 0xff)
            output.write(segmentLength and 0xff)
            repeat(payloadSize) { byteIndex -> output.write((byteIndex + index) and 0xff) }
            remaining -= segmentBytes
        }
        output.write(base, 20, base.size - 20)
        return output.toByteArray()
    }
}
