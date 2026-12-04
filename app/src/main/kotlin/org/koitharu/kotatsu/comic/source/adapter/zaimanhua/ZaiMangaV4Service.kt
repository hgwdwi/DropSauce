package org.koitharu.kotatsu.comic.source.adapter.zaimanhua

/**
 * Thin V4 use-case layer. It composes the transport and strict response contract but is not yet
 * registered as a production ComicSourceAdapter; that integration is deliberately a separate
 * acceptance step.
 */
internal class ZaiMangaV4Service(
    private val transport: ZaiMangaV4Transport,
) {
    suspend fun search(keyword: String, page: Int, allowedImageHosts: Set<String>): List<ZaiMangaV4Contract.SearchItem> {
        val raw = transport.json(ZaiMangaV4Contract.searchUrl(keyword, page))
        return ZaiMangaV4Contract.parseSearch(raw, allowedImageHosts)
    }

    suspend fun work(comicId: String, allowedImageHosts: Set<String>): ZaiMangaV4Contract.Work {
        val raw = transport.json(ZaiMangaV4Contract.detailUrl(comicId))
        return ZaiMangaV4Contract.parseWork(raw, comicId, allowedImageHosts)
    }

    suspend fun pages(
        comicId: String,
        chapterId: String,
        allowedImageHosts: Set<String>,
    ): List<String> {
        val raw = transport.json(ZaiMangaV4Contract.chapterUrl(comicId, chapterId))
        return ZaiMangaV4Contract.parsePages(raw, comicId, chapterId, allowedImageHosts)
    }
}
