package org.koitharu.kotatsu.comic.source.cache

import java.io.ByteArrayOutputStream
import java.util.Base64

/** Small deterministic encoded images for offline persistence tests; no Android decoder is involved. */
internal object ComicOfflineTestImages {
    private val pngBytes = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR4nGP4z8DwHwAFAAH/iZk9HQAAAABJRU5ErkJggg==",
    )

    fun jpeg(seed: Int): ByteArray {
        require(seed in 0..254)
        return byteArrayOf(
            0xff.toByte(), 0xd8.toByte(),
            0xff.toByte(), 0xc0.toByte(), 0x00, 0x0b, 0x08, 0x00, 0x01, 0x00, 0x01,
            0x01, 0x01, 0x11, 0x00,
            0xff.toByte(), 0xda.toByte(), 0x00, 0x08, 0x01, 0x01, 0x00, 0x00, 0x3f, 0x00,
            seed.toByte(), 0xff.toByte(), 0xd9.toByte(),
        )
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
        output.write(base, 0, 2) // SOI must remain the first marker.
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
        output.write(base, 2, base.size - 2)
        return output.toByteArray()
    }
}
