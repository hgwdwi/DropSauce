package org.koitharu.kotatsu.local.data.input

import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

/** Optional, bounded root ComicInfo.xml metadata for standalone ZIP/CBZ imports. */
internal object ComicArchiveMetadata {
    private const val MAX_BYTES = 256 * 1024
    data class Metadata(val title: String?, val authors: Set<String>, val summary: String?)

    fun read(file: File): Metadata? {
        return try {
            ZipFile(file).use { zip ->
                val entry = zip.getEntry("ComicInfo.xml") ?: return null
                if (entry.isDirectory || entry.size !in 1L..MAX_BYTES.toLong()) return null
                val bytes = zip.getInputStream(entry).use { input ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        if (output.size() > MAX_BYTES - n) return null
                        output.write(buffer, 0, n)
                    }
                    output.toByteArray()
                }
                parse(bytes)
            }
        } catch (_: IOException) {
            null
        }
    }

    fun parse(bytes: ByteArray): Metadata? {
        if (bytes.size !in 1..MAX_BYTES) return null
        val xml = try {
            Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
        } catch (_: java.nio.charset.CharacterCodingException) {
            return null
        }
        // No DTD or entity declarations in metadata; no external resources.
        if (xml.contains("<!DOCTYPE", ignoreCase = true) || xml.contains("<!ENTITY", ignoreCase = true)) return null
        val root = Jsoup.parse(xml, "", Parser.xmlParser()).children().singleOrNull {
            it.tagName() == "ComicInfo"
        } ?: return null
        fun field(name: String, limit: Int): String? = root.children().firstOrNull {
            it.tagName() == name
        }?.text()?.trim()?.take(limit)?.takeIf { it.isNotBlank() }
        val authors = field("Writer", 1024).orEmpty().split(',').map { it.trim() }
            .filter { it.isNotEmpty() }.take(32).toSet()
        val title = field("Title", 512) ?: field("Series", 512)
        val summary = field("Summary", 4000)
        return Metadata(title, authors, summary)
    }
}
