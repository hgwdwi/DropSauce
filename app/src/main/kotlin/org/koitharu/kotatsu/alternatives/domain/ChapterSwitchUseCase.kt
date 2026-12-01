package org.koitharu.kotatsu.alternatives.domain

import org.koitharu.kotatsu.core.db.MangaDatabase
import org.koitharu.kotatsu.core.model.isNovelSource
import org.koitharu.kotatsu.core.model.unwrap
import org.koitharu.kotatsu.core.parser.MangaDataRepository
import org.koitharu.kotatsu.core.parser.MangaRepository
import org.koitharu.kotatsu.parsers.model.Manga
import org.koitharu.kotatsu.parsers.model.MangaChapter
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

class ChapterSwitchUseCase @Inject constructor(
    private val database: MangaDatabase,
    private val mangaData: MangaDataRepository,
    private val factory: MangaRepository.Factory,
) {
    internal sealed interface Preview {
        data class Ready(val target: Manga, val original: MangaChapter, val chapter: MangaChapter,
            val confidence: ChapterSwitchMatcher.Confidence, val targetHasHistory: Boolean) : Preview
        data object NoHistory : Preview
        data object OriginalUnavailable : Preview
        data object DifferentWork : Preview
        data object NoMatch : Preview
        data object Ambiguous : Preview
    }

    private fun MangaChapter.metadata() = ChapterSwitchMatcher.Chapter(id, title, number, volume)

    internal suspend fun prepare(original: Manga, target: Manga): Preview {
        if (original.id == target.id || original.source.unwrap() == target.source.unwrap() ||
            original.source.isNovelSource != target.source.isNovelSource) return Preview.DifferentWork
        val history = database.getHistoryDao().find(original.id) ?: return Preview.NoHistory
        // Never recover by percentage or fetch the failing source: the saved chapter ID must exist.
        val cached = mangaData.findMangaById(original.id, withChapters = true)
        val old = (cached?.chapters.orEmpty() + original.chapters.orEmpty()).firstOrNull { it.id == history.chapterId }
            ?: return Preview.OriginalUnavailable
        val details = if (target.chapters.isNullOrEmpty()) {
            withTimeoutOrNull(45_000L) { factory.create(target.source).getDetails(target) }
                ?: return Preview.NoMatch
        } else target
        if (!ChapterSwitchMatcher.sameWorkTitle(cached?.title ?: original.title, details.title) ||
            !ChapterSwitchMatcher.compatibleAuthors(cached?.authors ?: original.authors, details.authors)) {
            return Preview.DifferentWork
        }
        val chapters = details.chapters.orEmpty()
        return when (val match = ChapterSwitchMatcher.match(old.metadata(), chapters.map { it.metadata() })) {
            ChapterSwitchMatcher.Result.NoMatch -> Preview.NoMatch
            ChapterSwitchMatcher.Result.Ambiguous -> Preview.Ambiguous
            is ChapterSwitchMatcher.Result.Unique -> {
                val chapter = chapters.singleOrNull { it.id == match.chapter.id } ?: return Preview.Ambiguous
                Preview.Ready(details, old, chapter, match.confidence, database.getHistoryDao().find(details.id) != null)
            }
        }
    }
}
