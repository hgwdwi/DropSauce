package org.koitharu.kotatsu.comic.source.cache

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
}
