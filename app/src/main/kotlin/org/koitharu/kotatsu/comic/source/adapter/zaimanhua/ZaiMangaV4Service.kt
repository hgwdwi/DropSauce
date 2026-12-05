package org.koitharu.kotatsu.comic.source.adapter.zaimanhua

/**
 * Thin V4 use-case layer. It composes the transport and strict response contract.
 * The registered native adapter owns source enablement, image-session binding, reader routing,
 * and the per-request permission gate.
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
        val work = ZaiMangaV4Contract.parseWork(raw, comicId, allowedImageHosts)
        if (!work.isHideChapter || work.canRead != true) return work
        val pcRaw = transport.json(ZaiMangaV4Contract.pcDetailUrl(comicId))
        return work.copy(chapters = ZaiMangaV4Contract.parsePcChapters(pcRaw, comicId))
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
