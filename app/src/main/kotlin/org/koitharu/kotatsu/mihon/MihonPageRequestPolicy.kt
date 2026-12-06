package org.koitharu.kotatsu.mihon

/** Preserve extension-owned fields; never replace an opaque/relative address with a guessed host. */
internal object MihonPageRequestPolicy {
    data class Reference(val index: Int, val pageUrl: String, val imageUrl: String?)

    fun reference(index: Int, pageUrl: String, imageUrl: String?): Reference? {
        if (!imageUrl.isNullOrBlank()) return Reference(index, pageUrl, imageUrl)
        if (pageUrl.isNotBlank()) return Reference(index, pageUrl, null)
        return null
    }

    /** Reject explicit non-raster error/placeholder responses before native page cache ingestion. */
    fun rejection(mime: String?): String? = when (mime?.lowercase(java.util.Locale.ROOT)) {
        "image/svg+xml" -> "SVG image response: possible placeholder or unsupported vector page. Retry or check source."
        "text/html", "application/xhtml+xml", "application/json" ->
            "Non-image response: possible error or access page. Check source."
        else -> null
    }
}
