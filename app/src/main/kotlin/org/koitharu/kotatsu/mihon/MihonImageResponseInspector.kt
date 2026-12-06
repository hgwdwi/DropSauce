package org.koitharu.kotatsu.mihon

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Response
import okhttp3.ResponseBody
import okio.BufferedSource
import java.io.IOException
import java.util.Locale

/** Bounded, non-consuming prefix inspection of extension-owned comic responses. */
internal object MihonImageResponseInspector {
    private const val PREFIX_LIMIT = 512L

    /** Only inspector-generated, bounded metadata may be sent to diagnostic logging. */
    internal class Rejected(reason: String, val diagnostic: String) : IOException("$reason $diagnostic")

    fun inspect(response: Response): Response {
        val original = response.body
        val declared = original.contentType()?.let { "${it.type}/${it.subtype}" }
        val prefix = response.peekBody(PREFIX_LIMIT).bytes()
        if (prefix.isEmpty()) throw Rejected("Empty comic image response.", evidence(response, prefix, declared))
        val detected = rasterMime(prefix)
        if (detected != null) {
            if (declared.equals(detected, ignoreCase = true)) return response
            val corrected = detected.toMediaType()
            // No additional network request or body copy; the same stream stays owned by the caller.
            return response.newBuilder()
                .header("Content-Type", detected)
                .body(object : ResponseBody() {
                    override fun contentType() = corrected
                    override fun contentLength() = original.contentLength()
                    override fun source(): BufferedSource = original.source()
                })
                .build()
        }
        val rejection = MihonPageRequestPolicy.rejection(declared)
        if (rejection != null) throw Rejected(rejection, evidence(response, prefix, declared))
        if (isTextError(prefix)) throw Rejected("Non-image body in comic image response. Check source.", evidence(response, prefix, declared))
        // Unknown binary formats remain with existing decoders. A prefix is not full validation.
        return response
    }

    /**
     * Only bounded metadata, never a raw URL, request header value or response text.
     * A recognized SVG prefix does not establish that it is a genuine manga page.
     */
    internal fun evidence(response: Response, prefix: ByteArray, declared: String?): String {
        val head = prefix.toString(Charsets.UTF_8).trimStart { it.isWhitespace() || it == '\uFEFF' }
            .lowercase(Locale.ROOT)
        val kind = when {
            prefix.isEmpty() -> "EMPTY"
            head.startsWith("<svg") || (head.startsWith("<?xml") && SVG_ROOT.containsMatchIn(head)) -> "SVG_PREFIX"
            head.startsWith("<!doctype html") || head.startsWith("<html") -> "HTML_PREFIX"
            head.startsWith("<?xml") -> "XML_PREFIX"
            head.startsWith("{") || head.startsWith("[") -> "JSON_PREFIX"
            else -> rasterMime(prefix) ?: "UNKNOWN_PREFIX"
        }
        // DNS hostname only: paths and queries can contain access tokens.
        val host = response.request.url.host
        val initialHost = generateSequence(response) { it.priorResponse }.take(16).last().request.url.host
        val request = response.request
        return "IMAGE_EVIDENCE[status=${response.code}; host=$host; initialHost=$initialHost; " +
            "mime=${declared?.take(100) ?: "unknown"}; length=${response.body.contentLength()}; " +
            "prefixBytes=${prefix.size}; kind=$kind; refererPresent=${request.header("Referer") != null}; " +
            "originPresent=${request.header("Origin") != null}]"
    }

    private val SVG_ROOT = Regex("<svg(?:\\s|>|/)")

    internal fun rasterMime(bytes: ByteArray): String? {
        fun match(offset: Int, vararg values: Int): Boolean =
            offset >= 0 && offset + values.size <= bytes.size &&
                values.indices.all { (bytes[offset + it].toInt() and 255) == values[it] }
        fun ascii(offset: Int, text: String): Boolean =
            offset >= 0 && offset + text.length <= bytes.size &&
                text.indices.all { bytes[offset + it].toInt() == text[it].code }

        return when {
            match(0, 0xff, 0xd8, 0xff) -> "image/jpeg"
            match(0, 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a) -> "image/png"
            ascii(0, "RIFF") && ascii(8, "WEBP") -> "image/webp"
            ascii(0, "GIF87a") || ascii(0, "GIF89a") -> "image/gif"
            match(0, 0xff, 0x0a) || match(0, 0, 0, 0, 12, 0x4a, 0x58, 0x4c, 0x20, 0x0d, 0x0a, 0x87, 0x0a) -> "image/jxl"
            ascii(4, "ftyp") && (ascii(8, "avif") || ascii(8, "avis")) -> "image/avif"
            else -> null
        }
    }

    internal fun isTextError(bytes: ByteArray): Boolean {
        val head = bytes.toString(Charsets.UTF_8).trimStart { it.isWhitespace() || it == '\uFEFF' }
            .lowercase(Locale.ROOT)
        return head.startsWith("<!doctype html") || head.startsWith("<html") ||
            head.startsWith("<?xml") || head.startsWith("<svg") ||
            head.startsWith("{") || head.startsWith("[")
    }
}
