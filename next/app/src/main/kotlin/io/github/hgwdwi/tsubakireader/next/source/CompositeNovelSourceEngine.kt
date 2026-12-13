package io.github.hgwdwi.tsubakireader.next.source

class CompositeNovelSourceEngine(
    private val legado: NovelSourceEngine,
    private val novelia: NovelSourceEngine
) : NovelSourceEngine {
    override val engineId: String = "novel-source-dispatch-v1"

    private fun delegate(source: SourceDescriptor): NovelSourceEngine =
        if (NoveliaNovelSourceEngine.supports(source)) novelia else legado

    override suspend fun test(source: SourceDescriptor): SourceTestReport =
        delegate(source).test(source)

    override suspend fun search(
        source: SourceDescriptor,
        request: NovelSearchRequest
    ): List<NovelSearchHit> = delegate(source).search(source, request)

    override suspend fun loadDetail(source: SourceDescriptor, detailUrl: String): NovelDetail =
        delegate(source).loadDetail(source, detailUrl)

    override suspend fun loadChapters(source: SourceDescriptor, detail: NovelDetail): List<NovelChapter> =
        delegate(source).loadChapters(source, detail)

    override suspend fun loadContent(source: SourceDescriptor, chapter: NovelChapter): NovelContent =
        delegate(source).loadContent(source, chapter)

    override suspend fun loadContent(
        source: SourceDescriptor,
        chapter: NovelChapter,
        options: NovelReadingOptions
    ): NovelContent = delegate(source).loadContent(source, chapter, options)
}
