package io.github.hgwdwi.tsubakireader.next.reader

import io.github.hgwdwi.tsubakireader.next.source.*
import java.io.IOException

/**
 * Deliberately network-incapable engine used when a chapter is opened from the offline
 * manager. All page bytes must come from MangaOfflineChapterStore; a missing/corrupt page
 * fails clearly instead of silently attempting a source request.
 */
internal class OfflineChapterImageUnavailableException :
    IOException("离线章节图片缺失或损坏，请返回离线管理重新下载该章节")

internal object OfflineOnlyMangaSourceEngine : MangaSourceEngine {
    override val engineId: String = "offline-only"

    override suspend fun test(source: SourceDescriptor): SourceTestReport =
        throw UnsupportedOperationException("离线阅读器不支持来源验收")

    override suspend fun search(
        source: SourceDescriptor,
        request: MangaSearchRequest
    ): List<MangaSearchHit> = throw UnsupportedOperationException("离线阅读器不支持搜索")

    override suspend fun loadDetail(source: SourceDescriptor, detailUrl: String): MangaDetail =
        throw UnsupportedOperationException("离线阅读器不支持详情解析")

    override suspend fun loadChapters(
        source: SourceDescriptor,
        detail: MangaDetail
    ): List<MangaChapter> = throw UnsupportedOperationException("离线阅读器不支持章节解析")

    override suspend fun loadPages(
        source: SourceDescriptor,
        chapter: MangaChapter
    ): List<MangaPageRef> = throw UnsupportedOperationException("离线阅读器不支持页面列表解析")

    override suspend fun fetchImage(source: SourceDescriptor, page: MangaPageRef): ByteArray =
        throw OfflineChapterImageUnavailableException()
}
