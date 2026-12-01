package org.koitharu.kotatsu.backup.local.domain

import android.util.JsonReader
import android.util.JsonToken
import kotlinx.serialization.json.Json
import org.koitharu.kotatsu.backup.local.data.model.BackupIndex
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

/** Structural inspection only: does not validate every record against its database schema. */
internal object BackupPreflight {
    const val MAX_ARCHIVE = 256L * 1024 * 1024
    const val MAX_ENTRY = 128L * 1024 * 1024
    const val MAX_EXPANDED = 512L * 1024 * 1024
    private const val MAX_ENTRIES = 64
    private const val MAX_RECORDS = 200_000
    private val json = Json { ignoreUnknownKeys = true }

    data class Review(val sha256: String, val index: BackupIndex?, val counts: Map<BackupSection, Int?>,
                      val unknownEntries: Int, val expandedBytes: Long)

    /** Copy provider bytes to a private temporary file; callers always delete it. */
    fun stage(input: InputStream, file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.outputStream().use { output ->
            val buffer = ByteArray(65536)
            var total = 0L
            while (true) {
                checkInterrupted()
                val n = input.read(buffer)
                if (n < 0) break
                if (n == 0) continue
                total += n
                require(total <= MAX_ARCHIVE) { "Backup archive too large" }
                output.write(buffer, 0, n)
                digest.update(buffer, 0, n)
            }
            require(total > 0) { "Empty backup" }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    }

    /** Re-stage provider bytes before applying; reviewed bytes must match exactly. */
    fun stageReviewed(input: InputStream, file: File, expectedDigest: String?): Review {
        val digest = stage(input, file)
        require(expectedDigest == null || expectedDigest == digest) { "Backup changed since review" }
        return inspect(file, digest)
    }

    fun inspect(file: File, digest: String): Review {
        require(file.length() in 1..MAX_ARCHIVE)
        val central = ZipFile(file).use { zip ->
            require(zip.size() in 1..MAX_ENTRIES) { "Invalid backup entry count" }
            zip.entries().asSequence().toList()
        }
        require(central.map { it.name.lowercase(Locale.ROOT) }.distinct().size == central.size) {
            "Duplicate backup entry"
        }
        val centralByName = central.associateBy { it.name }
        val names = mutableListOf<String>()
        val counts = linkedMapOf<BackupSection, Int?>()
        var index: BackupIndex? = null
        var expanded = 0L
        var unknown = 0
        ZipInputStream(file.inputStream().buffered()).use { zip ->
            while (true) {
                checkInterrupted()
                val entry = zip.nextEntry ?: break
                require(names.size < MAX_ENTRIES && !entry.isDirectory &&
                    entry.name.length in 1..128 && entry.name.none { it.isISOControl() } &&
                    '/' !in entry.name && '\\' !in entry.name && entry.name !in listOf(".", "..")) {
                    "Invalid backup entry"
                }
                require(names.none { it.equals(entry.name, ignoreCase = true) }) { "Duplicate backup entry" }
                names.add(entry.name)
                val section = BackupSection.of(entry)
                val limit = if (section == BackupSection.INDEX) 65536L else MAX_ENTRY
                require(entry.size <= limit) { "Backup section too large" }
                val bounded = object : FilterInputStream(zip) {
                    var bytes = 0L
                    fun account(n: Int) {
                        checkInterrupted()
                        if (n > 0) {
                            bytes += n
                            expanded += n
                            require(bytes <= limit && expanded <= MAX_EXPANDED) { "Expanded backup exceeds limit" }
                        }
                    }
                    override fun read(): Int = super.read().also { account(if (it < 0) 0 else 1) }
                    override fun read(b: ByteArray, off: Int, len: Int): Int =
                        super.read(b, off, len).also { account(it) }
                    override fun close() = Unit
                }
                when (section) {
                    null -> { unknown++; val buffer = ByteArray(8192); while (bounded.read(buffer) >= 0) checkInterrupted() }
                    BackupSection.INDEX -> {
                        val text = Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bounded.readBytes())).toString()
                        index = json.decodeFromString<List<BackupIndex>>(text).single()
                        require(index!!.formatVersion == BackupIndex.FORMAT_VERSION) { "Unsupported backup format version" }
                    }
                    else -> counts[section] = countRecords(bounded, section)
                }
                // Reading the complete entry verifies the ZIP stream's CRC and length.
                val drain = ByteArray(8192)
                while (bounded.read(drain) >= 0) checkInterrupted()
                zip.closeEntry()
                // Both views must describe the same entry, not just share a filename.
                val declared = requireNotNull(centralByName[entry.name]) { "Missing central backup entry" }
                require(entry.crc == declared.crc && entry.size == declared.size &&
                    entry.compressedSize == declared.compressedSize && entry.method == declared.method) {
                    "Backup entry metadata mismatch"
                }
            }
        }
        require(names.toSet() == centralByName.keys && counts.isNotEmpty()) { "Invalid or empty backup" }
        return Review(digest, index, counts, unknown, expanded)
    }

    private fun countRecords(input: InputStream, section: BackupSection): Int? {
        val reader = JsonReader(InputStreamReader(input, Charsets.UTF_8.newDecoder()))
        val objectSection = section in setOf(BackupSection.SETTINGS, BackupSection.SETTINGS_READER_GRID, BackupSection.FEED)
        val count = if (objectSection) {
            require(reader.peek() == JsonToken.BEGIN_OBJECT) { "Invalid backup object" }
            reader.skipValue()
            null
        } else {
            require(reader.peek() == JsonToken.BEGIN_ARRAY) { "Invalid backup array" }
            reader.beginArray()
            var n = 0
            while (reader.hasNext()) {
                checkInterrupted()
                require(++n <= MAX_RECORDS && reader.peek() == JsonToken.BEGIN_OBJECT) { "Invalid backup record" }
                reader.skipValue()
            }
            reader.endArray()
            n
        }
        require(reader.peek() == JsonToken.END_DOCUMENT) { "Trailing backup data" }
        return count
    }

    fun validateSelection(sections: Set<BackupSection>, review: Review) {
        require(sections.isNotEmpty() && review.counts.keys.containsAll(sections))
        require(BackupSection.FAVOURITES !in sections || BackupSection.CATEGORIES in sections)
        require(BackupSection.STATS !in sections || BackupSection.HISTORY in sections)
    }

    private fun checkInterrupted() {
        if (Thread.currentThread().isInterrupted) throw java.io.InterruptedIOException("Backup inspection interrupted")
    }
}
