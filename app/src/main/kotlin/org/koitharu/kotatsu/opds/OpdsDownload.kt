package org.koitharu.kotatsu.opds

import okhttp3.OkHttpClient
import okhttp3.Request
import org.koitharu.kotatsu.local.data.importer.LocalImportCopy
import java.io.File
import java.util.concurrent.TimeUnit

internal object OpdsDownload {
    const val MAX_BYTES = 256L * 1024 * 1024
    private val client = OkHttpClient.Builder()
        .followRedirects(false).followSslRedirects(false)
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(180, TimeUnit.SECONDS).build()

    fun extension(pageUrl: String, link: OpdsLink): String? {
        val base = runCatching { OpdsCatalog.secureUrl(pageUrl) }.getOrNull() ?: return null
        val target = runCatching { OpdsCatalog.secureUrl(link.url) }.getOrNull() ?: return null
        if (base.host != target.host || base.port != target.port) return null
        if (link.rel !in setOf("http://opds-spec.org/acquisition", "http://opds-spec.org/acquisition/open-access")) return null
        return when (link.type.substringBefore(';').trim().lowercase()) {
            "application/epub+zip" -> "epub"
            "application/vnd.comicbook+zip", "application/x-cbz" -> "cbz"
            "application/pdf" -> "pdf"
            else -> null
        }
    }

    fun fileName(title: String, extension: String): String {
        require(extension in setOf("epub", "cbz", "pdf"))
        val safe = title.map { if (it.isISOControl() || it in "/\\:*?\"<>|") '_' else it }
            .joinToString("").trim().trim('.').take(100).ifBlank { "Book" }
        return "$safe.$extension"
    }

    // Deliberately use currently free space; never request eviction of other apps’ caches.
    @android.annotation.SuppressLint("UsableSpace")
    fun download(pageUrl: String, link: OpdsLink, destination: File, session: OpdsSession? = null, allowGenericZip: Boolean = false, onCall: (okhttp3.Call?) -> Unit = {}, onProgress: (Long, Long) -> Unit = { _, _ -> }) {
        val ext = requireNotNull(extension(pageUrl, link)) { "Unsupported acquisition link" }
        require(destination.isFile && destination.length() == 0L)
        try {
            val url = OpdsCatalog.secureUrl(link.url)
            val builder = Request.Builder().url(url)
            val request = (session?.authorize(builder, url) ?: builder).build()
            val call = client.newCall(request)
            onCall(call)
            call.execute().use { response ->
                check(response.code == 200 && response.header("Content-Range") == null) { "Download HTTP ${response.code}" }
                val body = response.body
                require(body.contentLength() <= MAX_BYTES) { "Book too large" }
                val actual = body.contentType()?.let { "${it.type}/${it.subtype}" }
                require(actual == null || actual == "application/octet-stream" ||
                    extension(pageUrl, link.copy(type = actual)) == ext ||
                    (allowGenericZip && ext in setOf("epub", "cbz") && actual in setOf("application/zip", "application/x-zip-compressed"))) { "Unexpected book content type" }
                body.byteStream().use { input ->
                    destination.outputStream().use { output ->
                        val length = body.contentLength()
                        var total = 0L
                        val progressInput = object : java.io.FilterInputStream(input) {
                            override fun read(buffer: ByteArray, offset: Int, count: Int): Int {
                                val n = super.read(buffer, offset, count)
                                if (n > 0) {
                                    total += n
                                    onProgress(total, length)
                                }
                                return n
                            }
                        }
                        LocalImportCopy.copy(progressInput, output, { destination.parentFile?.usableSpace ?: 0L }, maxBytes = MAX_BYTES)
                    }
                }
            }
            require(validMagic(destination, ext)) { "Unexpected book file signature" }
        } catch (e: Exception) {
            destination.delete()
            throw e
        } finally {
            onCall(null)
        }
    }

    private fun validMagic(file: File, ext: String): Boolean {
        val head = ByteArray(5)
        val read = file.inputStream().use { input ->
            var offset = 0
            while (offset < head.size) {
                val n = input.read(head, offset, head.size - offset)
                if (n < 0) break
                offset += n
            }
            offset
        }
        return if (ext == "pdf") read == 5 && head.contentEquals("%PDF-".toByteArray())
        else read >= 4 && head[0] == 0x50.toByte() && head[1] == 0x4b.toByte() &&
            head[2] == 0x03.toByte() && head[3] == 0x04.toByte()
    }
}
