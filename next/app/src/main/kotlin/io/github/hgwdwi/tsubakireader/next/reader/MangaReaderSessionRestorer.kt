package io.github.hgwdwi.tsubakireader.next.reader

import io.github.hgwdwi.tsubakireader.next.data.MangaReaderResumeEntity
import io.github.hgwdwi.tsubakireader.next.data.SourceRecordEntity
import io.github.hgwdwi.tsubakireader.next.source.MangaChapter
import io.github.hgwdwi.tsubakireader.next.source.MangaDetail
import io.github.hgwdwi.tsubakireader.next.source.MangaPageRef
import io.github.hgwdwi.tsubakireader.next.source.MangaSourceEngine
import io.github.hgwdwi.tsubakireader.next.source.SourceDescriptor
import kotlinx.coroutines.CancellationException

sealed interface MangaReaderRestoreResult {
    data class Restored(
        val session: MangaReaderSession,
        val page: Int,
        val detail: MangaDetail?,
        val chapters: List<MangaChapter>,
        val usedOfflineFallback: Boolean,
        val sourceRevisionChanged: Boolean,
        val warning: String? = null,
    ) : MangaReaderRestoreResult

    data class Unavailable(val reason: String) : MangaReaderRestoreResult
}

/** Rebuilds a reader session from durable IDs; no live Engine or page list is serialized. */
class MangaReaderSessionRestorer(
    private val findSource: suspend (String) -> SourceRecordEntity?,
    private val engineFor: (SourceRecordEntity) -> MangaSourceEngine,
    private val loadOfflinePages: suspend (
        sourceId: String,
        revision: String,
        bookKey: String,
        chapterUrl: String,
    ) -> List<MangaPageRef>?,
) {
    suspend fun restore(record: MangaReaderResumeEntity): MangaReaderRestoreResult {
        if (!record.active) return MangaReaderRestoreResult.Unavailable("上次阅读已主动关闭")
        if (record.sourceId.isBlank() || record.bookKey.isBlank() || record.chapterUrl.isBlank()) {
            return MangaReaderRestoreResult.Unavailable("恢复记录缺少书源或章节标识")
        }

        var onlineFailure: String? = null
        val source = try {
            findSource(record.sourceId)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }

        if (source != null &&
            source.enabled &&
            source.classification in setOf("MANGA_NATIVE_JSON", "MANGA_MIHO_APK")
        ) {
            try {
                val descriptor = SourceDescriptor(
                    id = source.id,
                    name = source.name,
                    baseUrl = source.sourceUrl,
                    rawConfiguration = source.rawJson,
                    enabled = source.enabled,
                )
                val engine = engineFor(source)
                val detail = engine.loadDetail(descriptor, record.bookKey)
                require(detail.sourceId == source.id) { "书源返回了其他作品的详情" }
                val chapters = engine.loadChapters(descriptor, detail)
                val matching = chapters.withIndex().filter { it.value.url == record.chapterUrl }
                require(matching.size == 1) { "上次阅读的章节已不存在或 URL 不再唯一" }
                val chapterIndex = matching.single().index
                val chapter = chapters[chapterIndex]
                val cachedPages = loadOfflinePages(
                    source.id, source.sourcePackHash, record.bookKey, chapter.url
                )
                val pages = normalizeReaderPages(cachedPages ?: engine.loadPages(descriptor, chapter))
                val session = MangaReaderSession(
                    source = descriptor,
                    revision = source.sourcePackHash,
                    engine = engine,
                    bookTitle = detail.title,
                    bookKey = record.bookKey,
                    chapters = chapters,
                    chapterIndex = chapterIndex,
                    pages = pages,
                )
                val changed = source.sourcePackHash != record.sourceRevision
                return MangaReaderRestoreResult.Restored(
                    session = session,
                    page = restorePage(record.page, pages.size),
                    detail = detail,
                    chapters = chapters,
                    usedOfflineFallback = false,
                    sourceRevisionChanged = changed,
                    warning = if (changed) "书源版本已更新，已重新读取作品目录" else null,
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                onlineFailure = error.message?.takeIf(String::isNotBlank)
                    ?: "在线书源无法重建上次阅读会话"
            }
        } else {
            onlineFailure = when {
                source == null -> "原书源已不存在或尚未安装"
                !source.enabled -> "原书源当前已停用"
                else -> "原书源暂不可用"
            }
        }

        val offlinePages = try {
            loadOfflinePages(record.sourceId, record.sourceRevision, record.bookKey, record.chapterUrl)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
        if (offlinePages != null) {
            val pages = runCatching { normalizeReaderPages(offlinePages) }.getOrNull()
            if (pages != null) {
                val descriptor = SourceDescriptor(
                    id = record.sourceId,
                    name = record.sourceName,
                    baseUrl = "offline://local",
                    rawConfiguration = "{}",
                    enabled = false,
                )
                val chapter = MangaChapter(record.chapterTitle, record.chapterUrl, record.chapterOrder)
                val session = MangaReaderSession(
                    source = descriptor,
                    revision = record.sourceRevision,
                    engine = OfflineOnlyMangaSourceEngine,
                    bookTitle = record.bookTitle,
                    bookKey = record.bookKey,
                    chapters = listOf(chapter),
                    chapterIndex = 0,
                    pages = pages,
                )
                return MangaReaderRestoreResult.Restored(
                    session = session,
                    page = restorePage(record.page, pages.size),
                    detail = null,
                    chapters = listOf(chapter),
                    usedOfflineFallback = true,
                    sourceRevisionChanged = false,
                    warning = onlineFailure,
                )
            }
        }

        return MangaReaderRestoreResult.Unavailable(
            onlineFailure ?: "找不到可用的在线书源或完整离线章节"
        )
    }
}
