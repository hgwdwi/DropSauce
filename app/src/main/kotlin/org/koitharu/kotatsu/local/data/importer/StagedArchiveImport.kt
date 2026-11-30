package org.koitharu.kotatsu.local.data.importer

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption

/**
 * Stage single-file imports in a hidden directory on the destination filesystem.
 * Never intentionally overwrite an existing entry; serialize publication within this process.
 */
internal object StagedArchiveImport {
    private val publicationLock = Mutex()

    suspend fun <T> run(
        directory: File,
        name: String,
        prepare: suspend (File) -> File,
        validate: suspend (File) -> Unit,
        readPublished: suspend (File) -> T,
    ): T {
        requireSafeName(name)
        val staging = Files.createTempDirectory(directory.toPath(), ".archive-import-").toFile()
        var published: File? = null
        var success = false
        try {
            val prepared = prepare(File(staging, name))
            requireSafeName(prepared.name)
            if (prepared.canonicalFile.parentFile != staging.canonicalFile || !prepared.isFile) {
                throw IOException("Prepared file is outside staging directory or missing")
            }
            if (prepared.length() == 0L) throw IOException("Empty archive")
            validate(prepared)
            publicationLock.withLock {
                published = publish(prepared, directory)
            }
            // Reparse with the final path so the returned IDs and URIs do not reference staging.
            val result = readPublished(checkNotNull(published))
            success = true
            return result
        } finally {
            if (!success) published?.delete()
            staging.deleteRecursively()
        }
    }

    private fun requireSafeName(name: String) {
        require(name.isNotBlank() && !name.startsWith('.') &&
            name == File(name).name && '/' !in name && '\\' !in name &&
            name.none { it.isISOControl() }) { "Invalid import filename" }
    }

    private fun publish(file: File, directory: File): File {
        val extension = file.extension
        val base = file.nameWithoutExtension
        for (index in 0..9999) {
            val name = if (index == 0) file.name else
                base + "_" + index + if (extension.isEmpty()) "" else ".$extension"
            val output = File(directory, name)
            if (Files.exists(output.toPath(), LinkOption.NOFOLLOW_LINKS)) continue
            try {
                // No REPLACE_EXISTING or ATOMIC_MOVE (which may replace on some providers).
                Files.move(file.toPath(), output.toPath())
                return output
            } catch (_: FileAlreadyExistsException) {
                // A competing publisher chose this filename first.
            }
        }
        throw IOException("No available filename for ${file.name}")
    }
}
