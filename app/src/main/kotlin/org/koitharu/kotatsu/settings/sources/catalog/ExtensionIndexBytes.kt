package org.koitharu.kotatsu.settings.sources.catalog

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.GZIPInputStream

/** Bound both downloaded and decompressed index bytes; never allocate from a remote length. */
internal object ExtensionIndexBytes {
    const val MAX_BYTES = 32 * 1024 * 1024

    fun read(input: InputStream, limit: Int = MAX_BYTES): ByteArray {
        require(limit in 1..MAX_BYTES)
        val raw = bounded(input, limit)
        return if (raw.size >= 2 && raw[0] == 0x1f.toByte() && raw[1] == 0x8b.toByte()) {
            GZIPInputStream(raw.inputStream()).use { bounded(it, limit) }
        } else raw
    }

    private fun bounded(input: InputStream, limit: Int): ByteArray {
        val output = ByteArrayOutputStream(minOf(limit, 8192))
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (count == 0) continue
            require(count <= limit - output.size()) { "Extension index exceeds size limit" }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }
}
