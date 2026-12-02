package org.koitharu.kotatsu.comic.source

import okhttp3.Headers
import okhttp3.Response

/**
 * Optional transport capability implemented by sources that need custom image resolution,
 * headers, or byte transformation. The returned Response is owned by the caller and must be
 * closed after its body has been consumed.
 */
internal interface ComicPageContentProvider {
    suspend fun loadPageContent(page: ComicPage): ComicPageContent
}

/**
 * Resolved image transport data for the shared reader/download pipeline.
 *
 * A null [response] means the caller should fetch [url] with [headers] using its normal client.
 * A non-null [response] means the source supplied the final response (for example after extension
 * authentication, URL resolution, or image decryption).
 */
internal data class ComicPageContent(
    val url: String,
    val headers: Headers? = null,
    val response: Response? = null,
)
