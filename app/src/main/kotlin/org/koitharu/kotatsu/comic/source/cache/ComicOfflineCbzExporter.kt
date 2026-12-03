package org.koitharu.kotatsu.comic.source.cache

import java.io.BufferedOutputStream
import java.io.FilterOutputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal data class ComicOfflineCbzPage(
    val mime: String,
    val bytes: ByteArray,
)

/**
 * Writes a standards-compatible CBZ archive from verified offline page payloads.
 *
 * The page reader is called twice: first to validate the complete chapter before any archive
 * bytes are written, then to stream pages into the ZIP one at a time. A digest check between
 * passes prevents a changed payload from silently entering the archive.
 */
internal object ComicOfflineCbzExporter {

    private const val MAX_PAGES = 10_000
    private const val MAX_UNCOMPRESSED_BYTES = 1L shl 30
    private val pngSignature = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
    )

    private data class PageFingerprint(
        val size: Int,
        val sha256: ByteArray,
        val extension: String,
    )

    /**
     * Exports one complete offline chapter. The caller owns and closes [output].
     *
     * @return the total number of uncompressed image bytes written.
     */
    fun write(
        seriesTitle: String,
        chapterTitle: String,
        chapterOrdinal: Int,
        pageCount: Int,
        pageReader: (Int) -> ComicOfflineCbzPage?,
        output: OutputStream,
    ): Long {
        require(seriesTitle.isNotBlank() && seriesTitle.length <= 512)
        require(chapterTitle.isNotBlank() && chapterTitle.length <= 512)
        require(chapterOrdinal >= 0)
        require(pageCount in 1..MAX_PAGES)

        val fingerprints = ArrayList<PageFingerprint>(pageCount)
        var totalBytes = 0L
        repeat(pageCount) { index ->
            val page = requireNotNull(pageReader(index)) {
                "Offline chapter is missing page ${index + 1}"
            }
            val extension = validatePage(page, index)
            totalBytes = Math.addExact(totalBytes, page.bytes.size.toLong())
            require(totalBytes <= MAX_UNCOMPRESSED_BYTES) {
                "Offline chapter exceeds the CBZ export size limit"
            }
            fingerprints += PageFingerprint(
                size = page.bytes.size,
                sha256 = sha256(page.bytes),
                extension = extension,
            )
        }

        val entryWidth = maxOf(4, pageCount.toString().length)
        ZipOutputStream(BufferedOutputStream(NonClosingOutputStream(output))).use { zip ->
            repeat(pageCount) { index ->
                val expected = fingerprints[index]
                val page = requireNotNull(pageReader(index)) {
                    "Offline chapter changed during export at page ${index + 1}"
                }
                val extension = validatePage(page, index)
                require(page.bytes.size == expected.size &&
                    extension == expected.extension &&
                    sha256(page.bytes).contentEquals(expected.sha256)) {
                    "Offline page changed during export at page ${index + 1}"
                }

                val entryName = "${(index + 1).toString().padStart(entryWidth, '0')}.$extension"
                zip.putNextEntry(ZipEntry(entryName).apply { time = 0L })
                zip.write(page.bytes)
                zip.closeEntry()
            }

            val metadata = comicInfoXml(
                seriesTitle = seriesTitle,
                chapterTitle = chapterTitle,
                chapterOrdinal = chapterOrdinal,
                pageCount = pageCount,
            ).toByteArray(Charsets.UTF_8)
            zip.putNextEntry(ZipEntry("ComicInfo.xml").apply { time = 0L })
            zip.write(metadata)
            zip.closeEntry()
        }
        return totalBytes
    }

    private class NonClosingOutputStream(output: OutputStream) : FilterOutputStream(output) {
        override fun close() {
            flush()
        }
    }

    private fun validatePage(page: ComicOfflineCbzPage, index: Int): String {
        val bytes = page.bytes
        require(bytes.isNotEmpty()) { "Offline page ${index + 1} is empty" }
        return when (page.mime.lowercase(Locale.ROOT)) {
            "image/jpeg", "image/jpg" -> {
                require(bytes.size >= 3 &&
                    bytes[0] == 0xFF.toByte() &&
                    bytes[1] == 0xD8.toByte() &&
                    bytes[2] == 0xFF.toByte()) {
                    "Offline page ${index + 1} has an invalid JPEG signature"
                }
                "jpg"
            }
            "image/png" -> {
                require(bytes.size >= pngSignature.size &&
                    bytes.copyOfRange(0, pngSignature.size).contentEquals(pngSignature)) {
                    "Offline page ${index + 1} has an invalid PNG signature"
                }
                "png"
            }
            else -> throw IllegalArgumentException("Offline page ${index + 1} has an unsupported MIME type")
        }
    }

    private fun comicInfoXml(
        seriesTitle: String,
        chapterTitle: String,
        chapterOrdinal: Int,
        pageCount: Int,
    ): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")
        append("<ComicInfo>\n")
        append("  <Title>").append(xmlEscape(chapterTitle)).append("</Title>\n")
        append("  <Series>").append(xmlEscape(seriesTitle)).append("</Series>\n")
        append("  <Number>").append(chapterOrdinal).append("</Number>\n")
        append("  <PageCount>").append(pageCount).append("</PageCount>\n")
        append("</ComicInfo>\n")
    }

    private fun xmlEscape(value: String): String = buildString(value.length) {
        value.codePoints().forEach { codePoint ->
            val validXmlCharacter = codePoint == 0x9 || codePoint == 0xA || codePoint == 0xD ||
                codePoint in 0x20..0xD7FF ||
                codePoint in 0xE000..0xFFFD ||
                codePoint in 0x10000..0x10FFFF
            if (validXmlCharacter) {
                when (codePoint) {
                    0x26 -> append("&amp;")
                    0x3C -> append("&lt;")
                    0x3E -> append("&gt;")
                    0x22 -> append("&quot;")
                    0x27 -> append("&apos;")
                    else -> appendCodePoint(codePoint)
                }
            }
        }
    }

    private fun sha256(bytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(bytes)
}
