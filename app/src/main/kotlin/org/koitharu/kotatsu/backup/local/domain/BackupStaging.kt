package org.koitharu.kotatsu.backup.local.domain

import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.io.FilterOutputStream

/** Private temporary files owned only by native backup/restore operations. */
internal object BackupStaging {
    private val guard = Any()
    private val active = HashSet<File>()
    private val name = Regex("native-backup-(?:review|restore|write)-[0-9]+\\.zip")
    private const val MAX_AGE = 24L * 60 * 60 * 1000

    fun create(cache: File, kind: String): File = synchronized(guard) {
        require(kind in setOf("review", "restore", "write"))
        val directory = File(cache, "native-backup-stage")
        check(directory.isDirectory || directory.mkdirs())
        val now = System.currentTimeMillis()
        directory.listFiles().orEmpty().forEach {
            if (it !in active && name.matches(it.name) && it.isFile &&
                !java.nio.file.Files.isSymbolicLink(it.toPath()) &&
                it.lastModified() in 1..(now - MAX_AGE)) it.delete()
        }
        File.createTempFile("native-backup-$kind-", ".zip", directory).also { active.add(it) }
    }

    fun release(file: File) = synchronized(guard) {
        if (active.remove(file)) file.delete()
    }

    /** Limit bytes written to private staging; the ZIP's final directory is included. */
    fun bounded(output: OutputStream, limit: Long = BackupPreflight.MAX_ARCHIVE): OutputStream {
        require(limit > 0)
        return object : FilterOutputStream(output) {
            private var count = 0L
            private fun reserve(n: Int) {
                if (n.toLong() > limit - count) throw IOException("Backup exceeds size limit")
                count += n
            }
            override fun write(b: Int) { reserve(1); out.write(b) }
            override fun write(b: ByteArray, off: Int, len: Int) {
                require(off >= 0 && len >= 0 && off <= b.size - len)
                reserve(len)
                out.write(b, off, len)
            }
        }
    }
}
