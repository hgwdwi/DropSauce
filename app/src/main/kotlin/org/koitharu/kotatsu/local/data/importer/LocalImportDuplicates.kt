package org.koitharu.kotatsu.local.data.importer

import java.io.File
import java.io.InterruptedIOException
import java.security.MessageDigest
import java.util.Locale

/** Bounded exact-byte deduplication in the destination directory, not semantic title matching. */
internal object LocalImportDuplicates {
    const val MAX_CANDIDATES = 32
    const val MAX_HASH_BYTES = 512L * 1024 * 1024

    fun sha256(file: File): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                if (Thread.currentThread().isInterrupted) throw InterruptedIOException("Import cancelled")
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest()
    }

    fun find(stage: File, directory: File, outputName: String): File? {
        val size = stage.length()
        if (size <= 0 || size > MAX_HASH_BYTES / 2) return null
        val extension = outputName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val candidates = directory.listFiles().orEmpty().asSequence()
            .filter { it != stage && it.isFile && !java.nio.file.Files.isSymbolicLink(it.toPath()) &&
                it.length() == size && it.extension.lowercase(Locale.ROOT) == extension }
            .sortedWith(compareBy<File> { it.name != outputName }.thenBy { it.name })
            .take(minOf(MAX_CANDIDATES.toLong(), MAX_HASH_BYTES / size - 1).toInt()).toList()
        if (candidates.isEmpty()) return null
        val digest = sha256(stage)
        return candidates.firstOrNull { candidate ->
            try {
                val modified = candidate.lastModified()
                candidate.length() == size && sha256(candidate).contentEquals(digest) &&
                    candidate.length() == size && candidate.lastModified() == modified
            } catch (e: InterruptedIOException) {
                throw e
            } catch (_: java.io.IOException) {
                false
            }
        }
    }
}
