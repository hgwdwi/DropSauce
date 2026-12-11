package org.koitharu.kotatsu.comic.source

/**
 * Source-neutral entry point for resolving a page's final URL, request headers, and optional
 * source-owned response. The caller owns and closes any returned OkHttp Response.
 */
internal class ComicPageContentLoader(
    private val engine: ComicSourceEngine,
) {
    suspend fun load(page: ComicPage): ComicPageContent? = engine.loadPageContent(page)
}
