package org.koitharu.kotatsu.local.ui

import android.content.SharedPreferences
import androidx.lifecycle.SavedStateHandle
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import org.koitharu.kotatsu.local.data.LocalMangaRepository
import org.koitharu.kotatsu.local.data.input.EpubParser
import org.koitharu.kotatsu.local.domain.NovelSeries
import org.koitharu.kotatsu.history.data.HistoryRepository
import kotlinx.coroutines.flow.SharedFlow
import org.koitharu.kotatsu.R
import org.koitharu.kotatsu.core.model.toChipModel
import org.koitharu.kotatsu.core.nav.AppRouter
import org.koitharu.kotatsu.core.parser.MangaDataRepository
import org.koitharu.kotatsu.core.parser.MangaRepository
import org.koitharu.kotatsu.core.prefs.AppSettings
import org.koitharu.kotatsu.core.prefs.ListMode
import org.koitharu.kotatsu.core.ui.widgets.ChipsView
import org.koitharu.kotatsu.core.util.ext.MutableEventFlow
import org.koitharu.kotatsu.core.util.ext.call
import org.koitharu.kotatsu.core.util.ext.toFileOrNull
import org.koitharu.kotatsu.core.util.ext.toUriOrNull
import org.koitharu.kotatsu.explore.data.MangaSourcesRepository
import org.koitharu.kotatsu.explore.domain.ExploreRepository
import org.koitharu.kotatsu.filter.ui.FilterCoordinator
import org.koitharu.kotatsu.list.domain.ListFilterOption
import org.koitharu.kotatsu.list.domain.MangaListMapper
import org.koitharu.kotatsu.list.domain.QuickFilterListener
import org.koitharu.kotatsu.list.ui.model.EmptyState
import org.koitharu.kotatsu.list.ui.model.ListModel
import org.koitharu.kotatsu.list.ui.model.MangaListModel
import org.koitharu.kotatsu.list.ui.model.QuickFilter
import org.koitharu.kotatsu.list.ui.model.TipModel
import org.koitharu.kotatsu.local.data.LocalShelf
import org.koitharu.kotatsu.local.data.LocalShelfClassifier
import org.koitharu.kotatsu.local.data.LocalStorageChanges
import org.koitharu.kotatsu.local.data.LocalStorageManager
import org.koitharu.kotatsu.local.domain.DeleteLocalMangaUseCase
import org.koitharu.kotatsu.local.domain.model.LocalManga
import org.koitharu.kotatsu.parsers.model.Manga
import org.koitharu.kotatsu.remotelist.ui.RemoteListViewModel
import org.koitharu.kotatsu.settings.sources.catalog.ExtensionStoreManager
import javax.inject.Inject

@HiltViewModel
class LocalListViewModel @Inject constructor(
	private val savedStateHandle: SavedStateHandle,
	mangaRepositoryFactory: MangaRepository.Factory,
	filterCoordinator: FilterCoordinator,
	private val settings: AppSettings,
	mangaListMapper: MangaListMapper,
	private val deleteLocalMangaUseCase: DeleteLocalMangaUseCase,
	exploreRepository: ExploreRepository,
	@param:LocalStorageChanges private val localStorageChanges: SharedFlow<LocalManga?>,
	private val localStorageManager: LocalStorageManager,
	private val localRepository: LocalMangaRepository,
	private val historyRepository: HistoryRepository,
	sourcesRepository: MangaSourcesRepository,
	mangaDataRepository: MangaDataRepository,
	extensionStoreManager: ExtensionStoreManager,
) : RemoteListViewModel(
	savedStateHandle = savedStateHandle,
	mangaRepositoryFactory = mangaRepositoryFactory,
	filterCoordinator = filterCoordinator,
	settings = settings,
	mangaListMapper = mangaListMapper,
	exploreRepository = exploreRepository,
	sourcesRepository = sourcesRepository,
	mangaDataRepository = mangaDataRepository,
	extensionStoreManager = extensionStoreManager,
	localStorageChanges = localStorageChanges,
), SharedPreferences.OnSharedPreferenceChangeListener, QuickFilterListener {

	val onMangaRemoved = MutableEventFlow<Unit>()
	private val showInlineFilter: Boolean = savedStateHandle[AppRouter.KEY_IS_BOTTOMTAB] ?: false

	@Volatile
	var selectedShelf: LocalShelf = LocalShelf.ALL
		private set(value) {
			field = value
			savedStateHandle[KEY_LOCAL_SHELF] = value.name
		}

	init {
		selectedShelf = savedStateHandle.get<String>(KEY_LOCAL_SHELF)
			?.let { runCatching { LocalShelf.valueOf(it) }.getOrNull() }
			?: LocalShelf.ALL
		launchJob(Dispatchers.Default) {
			localStorageChanges
				.collect {
					loadList(filterCoordinator.snapshot(), append = false).join()
				}
		}
		settings.subscribe(this)
	}

	override suspend fun onBuildList(list: MutableList<ListModel>) {
		super.onBuildList(list)
		if (selectedShelf != LocalShelf.ALL && list.isEmpty()) {
			list.add(createEmptyState(canResetFilter = filterCoordinator.isFilterApplied))
		}
		if (showInlineFilter) {
			createFilterHeader(maxCount = 16)?.let {
				list.add(0, it)
			}
		}
		if (!localStorageManager.hasExternalStoragePermission(isReadOnly = true)) {
			for (item in list) {
				if (item !is MangaListModel) {
					continue
				}
				val file = item.manga.url.toUriOrNull()?.toFileOrNull() ?: continue
				if (localStorageManager.isOnExternalStorage(file)) {
					val tip = TipModel(
						key = "permission",
						title = R.string.external_storage,
						text = R.string.missing_storage_permission,
						icon = R.drawable.ic_storage,
						primaryButtonText = R.string.fix,
						secondaryButtonText = R.string.settings,
					)
					list.add(0, tip)
					return
				}
			}
		}
	}

	override fun setFilterOption(option: ListFilterOption, isApplied: Boolean) {
		if (option is ListFilterOption.Tag) {
			filterCoordinator.toggleTag(option.tag, isApplied)
		}
	}

	override fun toggleFilterOption(option: ListFilterOption) {
		if (option is ListFilterOption.Tag) {
			val tag = option.tag
			val isSelected = tag in filterCoordinator.snapshot().listFilter.tags
			filterCoordinator.toggleTag(option.tag, !isSelected)
		}
	}

	override fun clearFilter() = filterCoordinator.reset()

	override fun onCleared() {
		settings.unsubscribe(this)
	}

	override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
		if (key == AppSettings.KEY_LOCAL_MANGA_DIRS) {
			onRefresh()
		}
	}

	internal data class SeriesVolume(val manga: Manga, val progress: Int?)

	internal suspend fun loadNovelSeries(): List<NovelSeries.Group<SeriesVolume>> = withContext(Dispatchers.IO) {
		val books = localRepository.getList(0, null, null)
		val entries = books.mapNotNull { manga ->
			val file = manga.url.toUriOrNull()?.toFileOrNull() ?: return@mapNotNull null
			if (!file.isFile || !file.extension.equals("epub", ignoreCase = true)) return@mapNotNull null
			val book = try { EpubParser.parse(file) } catch (e: CancellationException) { throw e }
			catch (_: Exception) { return@mapNotNull null }
			val identity = NovelSeries.identify(book.title ?: manga.title, book.series, book.seriesPosition)
				?: NovelSeries.identify(file.nameWithoutExtension) ?: return@mapNotNull null
			val progress = historyRepository.getOne(manga)?.percent?.takeIf { it.isFinite() }
				?.coerceIn(0f, 1f)?.let { kotlin.math.round(it * 100).toInt() }
			NovelSeries.Entry(SeriesVolume(manga, progress), manga.title, manga.authors, identity)
		}
		NovelSeries.group(entries)
	}

	fun selectShelf(shelf: LocalShelf) {
		if (selectedShelf == shelf) return
		selectedShelf = shelf
		invalidateListPresentation()
	}

	fun delete(ids: Set<Long>) {
		launchLoadingJob(Dispatchers.Default) {
			deleteLocalMangaUseCase(ids)
			onMangaRemoved.call(Unit)
		}
	}

	override suspend fun mapMangaList(
		destination: MutableCollection<in ListModel>,
		manga: Collection<Manga>,
		mode: ListMode
	) {
		val shelf = selectedShelf
		val filteredManga = LocalShelfClassifier.filter(manga, shelf) { item ->
			item.url.toUriOrNull()?.toFileOrNull()
		}
		mangaListMapper.toListModelList(destination, filteredManga, mode, MangaListMapper.NO_SAVED)
	}

	override fun createEmptyState(canResetFilter: Boolean): EmptyState {
		if (canResetFilter) return super.createEmptyState(true)
		val (title, description) = when (selectedShelf) {
			LocalShelf.ALL -> R.string.text_local_holder_primary to R.string.text_local_holder_secondary
			LocalShelf.COMICS -> R.string.text_local_comics_empty to R.string.text_local_comics_empty_hint
			LocalShelf.NOVELS -> R.string.text_local_novels_empty to R.string.text_local_novels_empty_hint
		}
		return EmptyState(
			icon = R.drawable.ic_empty_local,
			textPrimary = title,
			textSecondary = description,
			actionStringRes = R.string._import,
		)
	}

	private suspend fun createFilterHeader(maxCount: Int): QuickFilter? {
		val appliedTags = filterCoordinator.snapshot().listFilter.tags
		val availableTags = repository.getFilterOptions().availableTags
		if (appliedTags.isEmpty() && availableTags.size < 3) {
			return null
		}
		val result = ArrayList<ChipsView.ChipModel>(minOf(availableTags.size, maxCount))
		appliedTags.mapTo(result) { tag ->
			ListFilterOption.Tag(tag).toChipModel(isChecked = true)
		}
		for (tag in availableTags) {
			if (result.size >= maxCount) {
				break
			}
			if (tag in appliedTags) {
				continue
			}
			result.add(ListFilterOption.Tag(tag).toChipModel(isChecked = false))
		}
		return QuickFilter(result)
	}
}

private const val KEY_LOCAL_SHELF = "local_library_shelf"
