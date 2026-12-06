package org.koitharu.kotatsu.search.ui.multi

import androidx.collection.ArraySet
import androidx.collection.LongSet
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import android.os.SystemClock
import java.net.SocketTimeoutException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.koitharu.kotatsu.R
import org.koitharu.kotatsu.core.model.LocalMangaSource
import org.koitharu.kotatsu.core.model.UnknownMangaSource
import org.koitharu.kotatsu.core.model.isNovelSource
import org.koitharu.kotatsu.core.model.isNsfw
import org.koitharu.kotatsu.core.model.unwrap
import org.koitharu.kotatsu.mihon.MihonServerReadiness
import org.koitharu.kotatsu.core.nav.AppRouter
import org.koitharu.kotatsu.core.prefs.AppSettings
import org.koitharu.kotatsu.core.prefs.ListMode
import org.koitharu.kotatsu.core.ui.BaseViewModel
import org.koitharu.kotatsu.core.util.ext.printStackTraceDebug
import org.koitharu.kotatsu.explore.data.MangaSourcesRepository
import org.koitharu.kotatsu.favourites.domain.FavouritesRepository
import org.koitharu.kotatsu.history.data.HistoryRepository
import org.koitharu.kotatsu.list.domain.MangaListMapper
import org.koitharu.kotatsu.list.ui.model.EmptyState
import org.koitharu.kotatsu.list.ui.model.ListHeader
import org.koitharu.kotatsu.list.ui.model.ListModel
import org.koitharu.kotatsu.list.ui.model.LoadingFooter
import org.koitharu.kotatsu.list.ui.model.LoadingState
import org.koitharu.kotatsu.parsers.model.Manga
import org.koitharu.kotatsu.parsers.model.MangaSource
import org.koitharu.kotatsu.parsers.util.runCatchingCancellable
import org.koitharu.kotatsu.search.domain.SearchOutcome
import org.koitharu.kotatsu.search.domain.SearchFailure
import org.koitharu.kotatsu.search.domain.SourceHealthState
import org.koitharu.kotatsu.search.domain.SourceHealthSnapshot
import org.koitharu.kotatsu.search.domain.SearchHealthStore
import org.koitharu.kotatsu.search.domain.SearchHealthLedger
import org.koitharu.kotatsu.search.domain.SearchSourceIdentity
import org.koitharu.kotatsu.search.domain.UnifiedSearchAggregation
import org.koitharu.kotatsu.search.domain.MangaGroupFilter
import org.koitharu.kotatsu.search.domain.AggregatedSearchEntry
import org.koitharu.kotatsu.search.domain.SearchPayload
import org.koitharu.kotatsu.search.domain.UnifiedWorkMatcher
import org.koitharu.kotatsu.search.domain.SearchKind
import org.koitharu.kotatsu.search.domain.SearchV2Helper
import javax.inject.Inject

private const val MAX_PARALLELISM = 4
private const val SOURCE_SEARCH_TIMEOUT_MS = 45_000L

@HiltViewModel
class SearchViewModel @Inject constructor(
	private val savedStateHandle: SavedStateHandle,
	private val mangaListMapper: MangaListMapper,
	private val searchHelperFactory: SearchV2Helper.Factory,
	private val sourcesRepository: MangaSourcesRepository,
	private val historyRepository: HistoryRepository,
	private val favouritesRepository: FavouritesRepository,
	private val settings: AppSettings,
	private val healthStore: SearchHealthStore,
) : BaseViewModel() {

	val query = savedStateHandle.get<String>(AppRouter.KEY_QUERY).orEmpty()
	val kind = savedStateHandle.get<SearchKind>(AppRouter.KEY_KIND) ?: SearchKind.SIMPLE
	/** Manga vs novel sources. Picked from the chip row on this screen and remembered for next time. */
	val novelScope = MutableStateFlow(savedStateHandle.get<Boolean>(AppRouter.KEY_INITIAL_NOVEL_SCOPE)
		?: settings.isGlobalSearchNovelScope)
	private val isNovelScope: Boolean
		get() = novelScope.value

	private val pinnedOnly = MutableStateFlow(settings.isSearchPinnedOnly)
	private val localOnly = MutableStateFlow(settings.isSearchLocalOnly)
	private val results = MutableStateFlow<List<SearchResultsListModel>>(emptyList())

	// Not `isLoading`: that StateFlow can flip true->false before this flow is even subscribed (a search
	// with no sources finishes in microseconds), and the collector would then wait forever for a `true`
	// that already happened, leaving the screen on its spinner.
	private val isSearching = MutableStateFlow(true)

	private var searchJob: Job? = null

	/** Bumped per search so a cancelled run's cleanup cannot clear the flag of the run replacing it. */
	@Volatile private var searchGeneration = 0

	/** Whether any search filter is on, for the toolbar badge. */
	val hasActiveFilters: StateFlow<Boolean> = combine(pinnedOnly, localOnly) { pinned, local ->
		pinned || local
	}.stateIn(viewModelScope + Dispatchers.Default, SharingStarted.Eagerly, false)

	val list: StateFlow<List<ListModel>> = combine(
		results,
		isSearching,
	) { list, loading ->
		// Sources with no results are always hidden. In a genre search, extensions that really filtered by
		// the genre come first; the ones that could only search its name as text go under a header.
		val (exact, fallback) = list.filter { it.list.isNotEmpty() || it.error != null }.partition { !it.isGenreFallback }
		val filteredList: List<ListModel> = if (fallback.isEmpty()) {
			exact
		} else {
			exact + ListHeader(R.string.genre_text_search_results) + fallback
		}
		when {
			filteredList.isEmpty() -> listOf(
				when {
					loading -> LoadingState
					else -> EmptyState(
						icon = R.drawable.ic_empty_common,
						textPrimary = R.string.nothing_found,
						textSecondary = R.string.text_search_holder_secondary,
						actionStringRes = 0,
					)
				},
			)

			loading -> filteredList + LoadingFooter()
			else -> filteredList
		}
	}.stateIn(viewModelScope + Dispatchers.Default, SharingStarted.Eagerly, listOf(LoadingState))

	init {
		doSearch()
	}

	fun getItems(ids: LongSet): Set<Manga> {
		val snapshot = results.value
		val result = ArraySet<Manga>(ids.size)
		snapshot.forEach { x ->
			for (item in x.list) {
				if (item.id in ids) {
					result.add(item.manga)
				}
			}
		}
		return result
	}

	/** Candidate versions from completed remote sections only. No library identity changes. */
	internal fun candidateVersions(manga: Manga): List<Manga> {
		if (isSearching.value) return emptyList()
		val selected = UnifiedSearchAggregation.native(manga)
		val entries = results.value.asSequence()
			.filter { it.titleResId == 0 && it.error == null && it.source != LocalMangaSource && it.source != UnknownMangaSource }
			.flatMap { it.list.asSequence() }
			.map { UnifiedSearchAggregation.native(it.manga) }
			.toList()
		if (entries.none { it.hit.identity == selected.hit.identity }) return emptyList()
		return UnifiedSearchAggregation.distinctEntries(listOf(selected) + entries)
			.filter { it.hit.identity == selected.hit.identity || UnifiedWorkMatcher.matches(selected.hit, it.hit) }
			.map { (it.payload as SearchPayload.Native).manga }
			.takeIf { versions -> versions.map { SearchSourceIdentity.from(it.source.unwrap()) }.distinct().size > 1 }
			.orEmpty()
	}

	internal fun sourceDiagnostics(): List<Pair<MangaSource, SourceHealthSnapshot>> =
			healthDetails().map { it.first to it.second.health }

	internal val healthPersistent get() = healthStore.persistent
	internal val healthStorageFailed get() = healthStore.storageFailed
	internal fun setHealthPersistence(enabled: Boolean) = launchLoadingJob(Dispatchers.IO) {
			healthStore.setPersistence(enabled)
	}
	internal fun clearHealth() = launchLoadingJob(Dispatchers.IO) { healthStore.clear() }

	internal fun healthDetails(): List<Pair<MangaSource, SearchHealthLedger.Summary>> {
		if (localOnly.value) return emptyList()
		val sources = if (pinnedOnly.value) sourcesRepository.getPinnedSources().toList() else sourcesRepository.getEnabledSources()
		return sources.filter { it.isNovelSource == isNovelScope }
			.distinctBy { SearchSourceIdentity.from(it.unwrap()) }
			.map { it to healthStore.summary(SearchSourceIdentity.from(it.unwrap()), System.currentTimeMillis()) }
	}

	fun retry() {
		doSearch()
	}

	internal fun successfulAlternativeSections(failed: SearchResultsListModel): List<SearchResultsListModel> {
		if (isSearching.value || localOnly.value || failed.error == null || failed.titleResId != 0 ||
			failed !in results.value || failed.source.isNovelSource != isNovelScope) return emptyList()
		val allowed = (if (pinnedOnly.value) sourcesRepository.getPinnedSources().toList()
			else sourcesRepository.getEnabledSources().toList()).map { SearchSourceIdentity.from(it.unwrap()) }.toSet()
		val failedIdentity = SearchSourceIdentity.from(failed.source.unwrap())
		return results.value.filter { section ->
			val identity = SearchSourceIdentity.from(section.source.unwrap())
			section.titleResId == 0 && section.error == null && section.list.isNotEmpty() &&
				!section.isGenreFallback && section.source != LocalMangaSource && section.source != UnknownMangaSource &&
				section.source.isNovelSource == isNovelScope && identity != failedIdentity && identity in allowed
		}.distinctBy { SearchSourceIdentity.from(it.source.unwrap()) }
			.sortedWith(compareByDescending<SearchResultsListModel> {
				val health = healthStore.summary(SearchSourceIdentity.from(it.source.unwrap()), System.currentTimeMillis()).health
				health.state == SourceHealthState.HEALTHY
			}.thenByDescending { it.list.size }).take(10)
	}

	/** Retry one failed remote source without discarding successful sections. */
	fun retrySource(item: SearchResultsListModel) {
		if (isSearching.value || item.error == null || item.titleResId != 0 || item.source == LocalMangaSource || item.source == UnknownMangaSource) return
		val source = item.source
		if (localOnly.value || source.isNovelSource != isNovelScope) return
		val allowed = if (pinnedOnly.value) sourcesRepository.getPinnedSources() else sourcesRepository.getEnabledSources()
		if (allowed.none { it == source } || item !in results.value) return
		val generation = ++searchGeneration
		isSearching.value = true
		searchJob = launchLoadingJob(Dispatchers.Default) {
			try {
				val replacement = searchSource(source)
				results.update { current ->
					if (generation != searchGeneration) current else current.flatMap {
						if (it === item) listOfNotNull(replacement) else listOf(it)
					}
				}
			} finally {
				if (generation == searchGeneration) isSearching.value = false
			}
		}
	}

	internal val canOpenMangaGroups: Boolean
		get() = !isNovelScope && !localOnly.value && !isSearching.value

	internal data class MangaGroupSnapshot(val entries: List<AggregatedSearchEntry>, val truncated: Boolean)

	/** Only completed successful remote manga sections; keep text genre fallback separate. */
	internal fun mangaGroupSnapshot(): MangaGroupSnapshot? {
		if (!canOpenMangaGroups) return null
		val entries = results.value.asSequence()
			.filter { it.titleResId == 0 && it.error == null && !it.isGenreFallback &&
				!it.source.isNovelSource && it.source != LocalMangaSource && it.source != UnknownMangaSource }
			.flatMap { it.list.asSequence().map { item -> item.manga } }
			.distinctBy { SearchSourceIdentity.from(it.source.unwrap()) to it.id }
			.take(MangaGroupFilter.MAX_HITS + 1).toList()
		return MangaGroupSnapshot(entries.take(MangaGroupFilter.MAX_HITS).map(UnifiedSearchAggregation::native),
			entries.size > MangaGroupFilter.MAX_HITS)
	}

	/** Completed remote novel hits only; no re-query or synthetic Manga identities. */
	internal fun nativeNovelSnapshot(): List<Manga> {
		if (!canOpenLegadoSearch || isSearching.value || query.trim().length > 256) return emptyList()
		return results.value.asSequence()
			.filter { it.titleResId == 0 && it.error == null && it.source.isNovelSource &&
				it.source != LocalMangaSource && it.source != UnknownMangaSource }
			.flatMap { it.list.asSequence().map { item -> item.manga } }
			.distinctBy { SearchSourceIdentity.from(it.source.unwrap()) to it.id }
			.take(500).toList()
	}

	internal val canOpenCustomMangaSearch: Boolean
		get() = !isNovelScope && !localOnly.value && !pinnedOnly.value &&
			!settings.isNsfwContentDisabled && !settings.isIncognitoModeEnabled(false) &&
			query.isNotBlank() && query.trim().length <= 256 &&
			(kind == SearchKind.SIMPLE || kind == SearchKind.TITLE)

	internal val canOpenLegadoSearch: Boolean
		get() = isNovelScope && !localOnly.value && !pinnedOnly.value &&
			query.isNotBlank() && (kind == SearchKind.SIMPLE || kind == SearchKind.TITLE)

	val isPinnedOnly: Boolean
		get() = pinnedOnly.value

	val isLocalOnly: Boolean
		get() = localOnly.value

	fun setPinnedOnly(value: Boolean) {
		if (pinnedOnly.value != value) {
			settings.isSearchPinnedOnly = value
			pinnedOnly.value = value
			retry()
		}
	}

	fun setNovelScope(value: Boolean) {
		if (novelScope.value != value) {
			settings.isGlobalSearchNovelScope = value
			savedStateHandle[AppRouter.KEY_INITIAL_NOVEL_SCOPE] = value
			novelScope.value = value
			retry()
		}
	}

	fun setLocalOnly(value: Boolean) {
		if (localOnly.value != value) {
			settings.isSearchLocalOnly = value
			localOnly.value = value
			retry()
		}
	}

	private fun doSearch() {
		val prevJob = searchJob
		val generation = ++searchGeneration
		isSearching.value = true
		searchJob = launchLoadingJob(Dispatchers.Default) {
			prevJob?.cancelAndJoin()
			try {
				withContext(Dispatchers.IO) { healthStore.initialize() }
				if (generation != searchGeneration) return@launchLoadingJob
				results.value = emptyList()
				// Source requests start right away instead of after the local phase (a full storage
				// scan with many downloads); their results still land below the local sections.
				val localDone = CompletableDeferred<Unit>()
				val remoteJobs = if (localOnly.value) {
					emptyList()
				} else {
					val sources = if (pinnedOnly.value) {
						sourcesRepository.getPinnedSources().toList()
					} else {
						sourcesRepository.getEnabledSources()
					}.filter { it.isNovelSource == isNovelScope }
					val semaphore = Semaphore(MAX_PARALLELISM)
					sources.map { source ->
						launch {
							val result = semaphore.withPermit { searchSource(source) }
							localDone.await()
							appendResult(result, generation)
						}
					}
				}
				appendResult(searchFavorites(), generation)
				appendResult(searchHistory(), generation)
				appendResult(searchLocal(), generation)
				localDone.complete(Unit)
				remoteJobs.joinAll()
			} finally {
				if (generation == searchGeneration) {
					isSearching.value = false
				}
			}
		}
	}

	// impl

	private suspend fun searchSource(source: MangaSource): SearchResultsListModel? {
		// Skip unconfigured self-hosted slots; recheck live preferences each search.
		if (!MihonServerReadiness.isReady(source)) return null
		val identity = SearchSourceIdentity.from(source.unwrap())
		val started = SystemClock.elapsedRealtime()
		val privateAtStart = settings.isIncognitoModeEnabled(source.isNsfw())
		suspend fun record(outcome: SearchOutcome, failure: SearchFailure? = null) {
			if (privateAtStart || settings.isIncognitoModeEnabled(source.isNsfw())) return
			val duration = (SystemClock.elapsedRealtime() - started).coerceAtLeast(0L)
			withContext(Dispatchers.IO) {
				healthStore.record(identity, outcome, duration, System.currentTimeMillis().coerceAtLeast(0L), failure)
			}
		}
		return runCatchingCancellable {
		val searchHelper = searchHelperFactory.create(source)
		// Wrap the nullable result so unsupported search is not mistaken for a timeout.
		val completed = withTimeoutOrNull(SOURCE_SEARCH_TIMEOUT_MS) { Result.success(searchHelper(query, kind)) }
			?: throw SocketTimeoutException("Search timed out")
		completed.getOrThrow()
	}.fold(
		onSuccess = { result ->
			// Null also means unsupported search capability; do not count it as a network success.
			if (result != null) record(if (result.manga.isEmpty()) SearchOutcome.EMPTY else SearchOutcome.RESULTS)
			if (result == null || result.manga.isEmpty()) {
				null
			} else {
				val list = mangaListMapper.toListModelList(
					manga = UnifiedSearchAggregation.combine(result.manga, null).map {
						(it.payload as SearchPayload.Native).manga
					},
					mode = ListMode.GRID,
				)
				SearchResultsListModel(
					titleResId = 0,
					source = source,
					list = list,
					error = null,
					listFilter = result.listFilter,
					sortOrder = result.sortOrder,
					isGenreFallback = result.isGenreFallback,
				)
			}
		},
		onFailure = { error ->
			val failure = SearchFailure.classify(error)
			if (failure == SearchFailure.CANCELLED) throw kotlinx.coroutines.CancellationException("Search cancelled", error)
			record(if (failure == SearchFailure.TIMEOUT) SearchOutcome.TIMEOUT else SearchOutcome.FAILED, failure)
			error.printStackTraceDebug()
			SearchResultsListModel(0, source, null, null, emptyList(), error)
		},
	)

	}

	private suspend fun searchHistory(): SearchResultsListModel? = runCatchingCancellable {
		historyRepository.search(query, kind, Int.MAX_VALUE)
			.filter { it.source.isNovelSource == isNovelScope }
	}.fold(
		onSuccess = { result ->
			if (result.isNotEmpty()) {
				SearchResultsListModel(
					titleResId = R.string.history,
					source = UnknownMangaSource,
					list = mangaListMapper.toListModelList(manga = result, mode = ListMode.GRID),
					error = null,
					listFilter = null,
					sortOrder = null,
				)
			} else {
				null
			}
		},
		onFailure = { error ->
			SearchResultsListModel(
				titleResId = R.string.history,
				source = UnknownMangaSource,
				list = emptyList(),
				error = error,
				listFilter = null,
				sortOrder = null,
			)
		},
	)

	private suspend fun searchFavorites(): SearchResultsListModel? = runCatchingCancellable {
		favouritesRepository.search(query, kind, Int.MAX_VALUE)
			.filter { it.source.isNovelSource == isNovelScope }
	}.fold(
		onSuccess = { result ->
			if (result.isNotEmpty()) {
				SearchResultsListModel(
					titleResId = R.string.favourites,
					source = UnknownMangaSource,
					list = mangaListMapper.toListModelList(
						manga = result,
						mode = ListMode.GRID,
						flags = MangaListMapper.NO_FAVORITE,
					),
					error = null,
					listFilter = null,
					sortOrder = null,
				)
			} else {
				null
			}
		},
		onFailure = { error ->
			SearchResultsListModel(
				titleResId = R.string.favourites,
				source = UnknownMangaSource,
				list = emptyList(),
				error = error,
				listFilter = null,
				sortOrder = null,
			)
		},
	)

	private suspend fun searchLocal(): SearchResultsListModel? = if (isNovelScope) {
		null
	} else runCatchingCancellable {
		searchHelperFactory.create(LocalMangaSource).invoke(query, kind)
	}.fold(
		onSuccess = { result ->
			if (!result?.manga.isNullOrEmpty()) {
				SearchResultsListModel(
					titleResId = 0,
					source = LocalMangaSource,
					list = mangaListMapper.toListModelList(
						manga = result.manga,
						mode = ListMode.GRID,
						flags = MangaListMapper.NO_SAVED,
					),
					error = null,
					listFilter = result.listFilter,
					sortOrder = result.sortOrder,
				)
			} else {
				null
			}
		},
		onFailure = { error ->
			SearchResultsListModel(
				titleResId = 0,
				source = LocalMangaSource,
				list = emptyList(),
				error = error,
				listFilter = null,
				sortOrder = null,
			)
		},
	)

	private fun appendResult(item: SearchResultsListModel?, generation: Int) {
		if (item != null) {
			results.update { current -> if (generation == searchGeneration) current + item else current }
		}
	}

}
