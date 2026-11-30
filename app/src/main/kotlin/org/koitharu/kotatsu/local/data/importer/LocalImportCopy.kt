package org.koitharu.kotatsu.local.data.importer

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.InterruptedIOException

/** Limit compressed input copies; decompression and directory imports have separate paths. */
internal object LocalImportCopy {
    const val MAX_BYTES = 1024L * 1024 * 1024
    const val RESERVE_BYTES = 32L * 1024 * 1024

    fun copy(input: InputStream, output: OutputStream, available: () -> Long,
             maxBytes: Long = MAX_BYTES, reserve: Long = RESERVE_BYTES): Long {
        require(maxBytes > 0 && reserve >= 0)
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException("Import cancelled")
            val count = input.read(buffer)
            if (count < 0) break
            if (count == 0) continue
            if (total > maxBytes - count) throw IOException("Archive input too large")
            if (available() - reserve < count) throw IOException("Insufficient import storage")
            output.write(buffer, 0, count)
            total += count
        }
        if (total == 0L) throw IOException("Empty archive")
        return total
    }
}
