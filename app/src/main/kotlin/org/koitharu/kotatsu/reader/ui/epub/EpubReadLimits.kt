package org.koitharu.kotatsu.reader.ui.epub

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException

internal object EpubReadLimits {
    const val HTML_BYTES = 8 * 1024 * 1024
    const val HTML_CHARS = 2 * 1024 * 1024
    const val IMAGE_BYTES = 8 * 1024 * 1024
    const val MAX_IMAGE_DIMENSION = 16384
    const val IMAGE_PIXELS = 4_000_000L
    const val MAX_EMBEDDED_IMAGES = 24

    fun read(input: InputStream, declaredSize: Long, limit: Int): ByteArray {
        require(limit > 0)
        if (declaredSize > limit) throw IOException("EPUB entry exceeds size limit")
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException("Read interrupted")
            val n = input.read(buffer)
            if (n < 0) break
            if (n == 0) continue
            if (output.size() > limit - n) throw IOException("EPUB entry exceeds size limit")
            output.write(buffer, 0, n)
        }
        return output.toByteArray()
    }

    fun sampleSize(width: Int, height: Int): Int? {
        if (width !in 1..MAX_IMAGE_DIMENSION || height !in 1..MAX_IMAGE_DIMENSION) return null
        var sample = 1
        while (((width.toLong() + sample - 1) / sample) *
            ((height.toLong() + sample - 1) / sample) > IMAGE_PIXELS) sample *= 2
        return sample
    }
}
