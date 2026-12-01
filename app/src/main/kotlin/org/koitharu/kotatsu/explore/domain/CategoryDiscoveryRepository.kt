package org.koitharu.kotatsu.explore.domain

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import org.koitharu.kotatsu.core.model.forSuggestions
import org.koitharu.kotatsu.core.model.isNovelSource
import org.koitharu.kotatsu.core.model.isNsfw
import org.koitharu.kotatsu.core.parser.MangaRepository
import org.koitharu.kotatsu.core.prefs.AppSettings
import org.koitharu.kotatsu.explore.data.MangaSourcesRepository
import org.koitharu.kotatsu.parsers.model.Manga
import org.koitharu.kotatsu.parsers.model.MangaListFilter
import org.koitharu.kotatsu.parsers.model.MangaSource
import org.koitharu.kotatsu.parsers.model.SortOrder
import org.koitharu.kotatsu.suggestions.domain.TagsBlacklist
import javax.inject.Inject

/** Explicit, bounded category requests. Source-local ordering is not a global ranking. */
internal class CategoryDiscoveryRepository @Inject constructor(
    private val settings: AppSettings,
    private val sources: MangaSourcesRepository,
    private val factory: MangaRepository.Factory,
) {
    enum class Status { RESULTS, EMPTY, UNSUPPORTED, FAILED, TIMEOUT }
    data class Section(val source: MangaSource, val status: Status, val order: SortOrder? = null,
        val books: List<Manga> = emptyList())

    fun availableSources(novel: Boolean): List<MangaSource> =
        sources.getEnabledSources().forSuggestions(settings.isSuggestionsExcludeNsfw || settings.isNsfwContentDisabled)
            .filter { it.isNovelSource == novel }.distinct()

    suspend fun discover(category: DiscoveryCategory, novel: Boolean, selected: Set<MangaSource>, genre: DiscoveryGenre? = null): List<Section> = coroutineScope {
        require(selected.size <= MAX_SOURCES)
        val excludeNsfw = settings.isSuggestionsExcludeNsfw || settings.isNsfwContentDisabled
        val blacklist = TagsBlacklist(settings.suggestionsTagsBlacklist, 0.4f)
        val allowed = availableSources(novel).filter { it in selected }
        val permits = Semaphore(3)
        allowed.map { source ->
            async {
                permits.withPermit {
                    try {
                        withTimeoutOrNull(45_000L) {
                            val repo = factory.create(source)
                            val order = category.supportedOrder(repo.sortOrders)
                                ?: return@withTimeoutOrNull Section(source, Status.UNSUPPORTED)
                            val tag = if (genre == null) null else {
                                repo.getFilterOptions().availableTags
                                    .filter { genre.matches(it.title) && it !in blacklist }
                                    .sortedBy { it.title }
                                    .firstOrNull()
                                    ?: return@withTimeoutOrNull Section(source, Status.UNSUPPORTED, order)
                            }
                            val books = ArrayList<Manga>()
                            val seen = HashSet<Long>()
                            for (book in repo.getList(0, order, MangaListFilter(tags = setOfNotNull(tag))).take(60)) {
                                if (books.size >= MAX_BOOKS) break
                                if (!seen.add(book.id) || (excludeNsfw && book.isNsfw())) continue
                                val checked = if (blacklist.isNotEmpty() && book.tags.isEmpty()) {
                                    repo.getDetails(book).copy(chapters = null)
                                } else book
                                if ((excludeNsfw && checked.isNsfw()) || checked in blacklist) continue
                                books.add(checked)
                            }
                            Section(source, if (books.isEmpty()) Status.EMPTY else Status.RESULTS, order, books)
                        } ?: Section(source, Status.TIMEOUT)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        Section(source, Status.FAILED)
                    }
                }
            }
        }.awaitAll()
    }

    companion object {
        const val MAX_SOURCES = 8
        const val MAX_BOOKS = 20
    }
}
