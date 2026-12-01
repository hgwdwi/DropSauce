package org.koitharu.kotatsu.local.ui

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.view.ActionMode
import androidx.fragment.app.viewModels
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.core.view.ViewCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koitharu.kotatsu.legado.OnlineReaderWallpaperStore
import org.koitharu.kotatsu.reader.ui.epub.EpubWallpaperDrawable
import org.koitharu.kotatsu.core.util.ext.getThemeColor
import kotlinx.coroutines.launch
import com.google.android.material.snackbar.Snackbar
import org.koitharu.kotatsu.R
import org.koitharu.kotatsu.core.model.LocalMangaSource
import org.koitharu.kotatsu.core.nav.router
import org.koitharu.kotatsu.core.ui.dialog.showConfirmDialog
import org.koitharu.kotatsu.core.ui.list.ListSelectionController
import org.koitharu.kotatsu.core.ui.widgets.TipView
import org.koitharu.kotatsu.core.util.ext.addMenuProvider
import org.koitharu.kotatsu.core.util.ext.observeEvent
import org.koitharu.kotatsu.core.util.ext.tryLaunch
import org.koitharu.kotatsu.databinding.FragmentListBinding
import org.koitharu.kotatsu.databinding.ViewLocalShelfSelectorBinding
import org.koitharu.kotatsu.legado.OnlineNovelShelfDialog
import org.koitharu.kotatsu.legado.OnlineNovelReaderDialog
import org.koitharu.kotatsu.legado.OnlineLibraryOverviewLoader
import org.koitharu.kotatsu.legado.OnlineLibraryNavigation
import org.koitharu.kotatsu.legado.LegadoSourcesDialog
import org.koitharu.kotatsu.local.data.LocalShelf
import org.koitharu.kotatsu.filter.ui.FilterCoordinator
import org.koitharu.kotatsu.list.ui.MangaListFragment
import org.koitharu.kotatsu.core.ui.util.ReversibleAction
import org.koitharu.kotatsu.core.util.ext.call
import org.koitharu.kotatsu.parsers.model.MangaListFilter
import org.koitharu.kotatsu.remotelist.ui.RemoteListFragment
import org.koitharu.kotatsu.settings.storage.RequestStorageManagerPermissionContract

class LocalListFragment : MangaListFragment(), FilterCoordinator.Owner {

	private val permissionRequestLauncher = registerForActivityResult(
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
			RequestStorageManagerPermissionContract()
		} else {
			ActivityResultContracts.RequestPermission()
		},
	) {
		if (it) {
			viewModel.onRefresh()
		}
	}

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		val args = arguments ?: Bundle(1)
		args.putString(
			RemoteListFragment.ARG_SOURCE,
			LocalMangaSource.name,
		) // required by FilterCoordinator
		arguments = args
	}

	override val viewModel by viewModels<LocalListViewModel>()

	override val filterCoordinator: FilterCoordinator
		get() = viewModel.filterCoordinator

	override fun onViewBindingCreated(binding: FragmentListBinding, savedInstanceState: Bundle?) {
		super.onViewBindingCreated(binding, savedInstanceState)
		addMenuProvider(LocalListMenuProvider(this, this::onEmptyActionClick, this::openLibrarySearch, this::openShelfAppearance))
		bindShelfWallpaper(binding)
		parentFragmentManager.setFragmentResultListener(LibrarySearchDialog.RESULT, viewLifecycleOwner) { _, result ->
			val query = result.getString(LibrarySearchDialog.ARG_QUERY).orEmpty().take(LibrarySearchDialog.MAX_QUERY)
			when (result.getString(LibrarySearchDialog.ARG_SCOPE)) {
				LibrarySearchDialog.LOCAL -> {
					val snapshot = filterCoordinator.snapshot()
					if (filterCoordinator.capabilities.isSearchSupported) {
						if (query.isNotEmpty() && !filterCoordinator.capabilities.isSearchWithFiltersSupported &&
							snapshot.listFilter.hasNonSearchOptions()) {
							filterCoordinator.set(MangaListFilter(query = query))
							viewModel.onActionDone.call(ReversibleAction(R.string.filter_search_warning) {
								filterCoordinator.set(snapshot.listFilter)
							})
						} else filterCoordinator.setQuery(query)
					}
				}
				LibrarySearchDialog.ONLINE -> OnlineLibraryNavigation.openShelf(parentFragmentManager, query)
				LibrarySearchDialog.LOCAL_FILTER -> if (router.isFilterSupported()) router.showFilterSheet()
			}
		}
		val shelfBinding = ViewLocalShelfSelectorBinding.inflate(layoutInflater, binding.root, false)
		binding.root.addView(shelfBinding.root, binding.root.indexOfChild(binding.swipeRefreshLayout))
		shelfBinding.shelfToggleGroup.check(
			when (viewModel.selectedShelf) {
				LocalShelf.ALL -> R.id.shelfAll
				LocalShelf.COMICS -> R.id.shelfComics
				LocalShelf.NOVELS -> R.id.shelfNovels
			},
		)
		shelfBinding.shelfToggleGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
			if (isChecked) {
				viewModel.selectShelf(
					when (checkedId) {
						R.id.shelfComics -> LocalShelf.COMICS
						R.id.shelfNovels -> LocalShelf.NOVELS
						else -> LocalShelf.ALL
					},
				)
			}
		}
		shelfBinding.openOnlineShelf.setOnClickListener {
			OnlineLibraryNavigation.openShelf(parentFragmentManager)
		}
		shelfBinding.openOnlineSources.setOnClickListener {
			OnlineLibraryNavigation.openSources(parentFragmentManager)
		}
		ViewCompat.setAccessibilityHeading(shelfBinding.localCollectionHeading, true)
		bindOnlineOverview(shelfBinding)
		viewModel.onMangaRemoved.observeEvent(viewLifecycleOwner) { onItemRemoved() }
	}

	private fun openShelfAppearance() {
		val manager = parentFragmentManager
		if (!manager.isStateSaved && manager.findFragmentByTag(ShelfWallpaperSettingsDialog.TAG) == null) {
			ShelfWallpaperSettingsDialog().showNow(manager, ShelfWallpaperSettingsDialog.TAG)
		}
	}

	private fun bindShelfWallpaper(binding: FragmentListBinding) {
		val owner = viewLifecycleOwner
		val app = requireContext().applicationContext
		val original = binding.recyclerView.background
		val paper = binding.root.context.getThemeColor(com.google.android.material.R.attr.colorSurface)
		val store = OnlineReaderWallpaperStore(app, OnlineReaderWallpaperStore.Scope.SHELF)
		val drawable = EpubWallpaperDrawable()
		var loadJob: Job? = null
		fun reload() {
			loadJob?.cancel()
			loadJob = owner.lifecycleScope.launch {
				val image = try {
					withContext(Dispatchers.IO) { store.load() }
				} catch (e: CancellationException) {
					throw e
				} catch (_: Exception) {
					null
				}
				val opacity = ShelfWallpaperPreferences.opacity(app)
				if (image == null || opacity == 0) {
					drawable.update(paper, null, 0)
					binding.recyclerView.background = original
				} else {
					drawable.update(paper, image, opacity,
						org.koitharu.kotatsu.legado.WallpaperPlacementStore.load(app, OnlineReaderWallpaperStore.Scope.SHELF), allowEnhanced = true)
					binding.recyclerView.background = drawable
				}
			}
		}
		parentFragmentManager.setFragmentResultListener(ShelfWallpaperSettingsDialog.RESULT, owner) { _, _ -> reload() }
		owner.lifecycle.addObserver(object : DefaultLifecycleObserver {
			override fun onResume(owner: LifecycleOwner) { reload() }
			override fun onDestroy(owner: LifecycleOwner) {
				loadJob?.cancel()
				drawable.update(paper, null, 0)
				binding.recyclerView.background = original
			}
		})
		reload()
	}

	private fun openLibrarySearch() {
		val manager = parentFragmentManager
		if (OnlineLibraryNavigation.canOpenReader(manager) &&
			manager.fragments.none { it is LibrarySearchDialog || it is OnlineNovelShelfDialog || it is LegadoSourcesDialog }) {
			LibrarySearchDialog.newInstance(filterCoordinator.snapshot().listFilter.query)
				.showNow(manager, LibrarySearchDialog.TAG)
		}
	}

	private fun bindOnlineOverview(binding: ViewLocalShelfSelectorBinding) {
		val owner = viewLifecycleOwner
		val manager = parentFragmentManager
		val loader = OnlineLibraryOverviewLoader(requireContext())
		var refreshJob: Job? = null
		var refreshPending = false
		var opening = false

		fun refresh() {
			refreshPending = true
			if (refreshJob?.isActive == true) return
			binding.onlineRecent.visibility = View.GONE
			binding.onlineRecent.setOnClickListener(null)
			binding.onlineSummary.setText(R.string.tsubaki_library_online_loading)
			refreshJob = owner.lifecycleScope.launch {
				while (refreshPending) {
					refreshPending = false
					try {
						val summary = loader.load()
						if (refreshPending) continue
						binding.onlineSummary.text = getString(R.string.tsubaki_library_online_summary,
							summary.total, summary.unavailable)
						val entry = summary.recent ?: continue
						binding.onlineRecent.text = getString(R.string.tsubaki_library_online_resume, entry.title)
						binding.onlineRecent.visibility = View.VISIBLE
						binding.onlineRecent.isEnabled = !opening
						binding.onlineRecent.setOnClickListener {
							if (!opening && owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
								OnlineLibraryNavigation.canOpenReader(manager) &&
								manager.fragments.none { it is OnlineNovelShelfDialog || it is LegadoSourcesDialog || it is LibrarySearchDialog }) {
								opening = true
								binding.onlineRecent.isEnabled = false
								owner.lifecycleScope.launch {
									try {
										val source = loader.resolve(entry)
										if (source != null && owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
											OnlineLibraryNavigation.canOpenReader(manager) &&
											manager.fragments.none { it is OnlineNovelShelfDialog || it is LegadoSourcesDialog || it is LibrarySearchDialog }) {
											OnlineNovelReaderDialog.newInstance(source, entry.seed(),
												expectedSourceFingerprint = entry.sourceFingerprint)
												.showNow(manager, OnlineLibraryNavigation.READER_TAG)
										} else {
											refresh()
										}
									} catch (e: CancellationException) {
										throw e
									} catch (_: Exception) {
										binding.onlineSummary.setText(R.string.tsubaki_library_online_error)
										binding.onlineRecent.visibility = View.GONE
									} finally {
										opening = false
										binding.onlineRecent.isEnabled = true
									}
								}
							}
						}
					} catch (e: CancellationException) {
						throw e
					} catch (_: Exception) {
						if (!refreshPending) binding.onlineSummary.setText(R.string.tsubaki_library_online_error)
					}
				}
			}
		}

		val callbacks = object : FragmentManager.FragmentLifecycleCallbacks() {
			override fun onFragmentDetached(fm: FragmentManager, f: Fragment) {
				if (f is OnlineNovelShelfDialog || f is OnlineNovelReaderDialog || f is LegadoSourcesDialog) refresh()
			}
		}
		manager.registerFragmentLifecycleCallbacks(callbacks, false)
		owner.lifecycle.addObserver(object : DefaultLifecycleObserver {
			override fun onResume(owner: LifecycleOwner) { refresh() }
			override fun onDestroy(owner: LifecycleOwner) {
				manager.unregisterFragmentLifecycleCallbacks(callbacks)
				refreshJob?.cancel()
				binding.onlineRecent.setOnClickListener(null)
			}
		})
	}

	override fun onEmptyActionClick() {
		router.showImportDialog()
	}

	override fun onFilterClick(view: View?) {
		router.showFilterSheet()
	}

	override fun onPrimaryButtonClick(tipView: TipView) {
		if (!permissionRequestLauncher.tryLaunch(Manifest.permission.READ_EXTERNAL_STORAGE)) {
			Snackbar.make(tipView, R.string.operation_not_supported, Snackbar.LENGTH_SHORT).show()
		}
	}

	override fun onSecondaryButtonClick(tipView: TipView) {
		router.openDirectoriesSettings()
	}

	override fun onScrolledToEnd() = viewModel.loadNextPage()

	override fun onCreateActionMode(
		controller: ListSelectionController,
		menuInflater: MenuInflater,
		menu: Menu,
	): Boolean {
		menuInflater.inflate(R.menu.mode_local, menu)
		return super.onCreateActionMode(controller, menuInflater, menu)
	}

	override fun onActionItemClicked(
		controller: ListSelectionController,
		mode: ActionMode?,
		item: MenuItem,
	): Boolean {
		return when (item.itemId) {
			R.id.action_favourite -> {
				val ids = selectedItemsIds
				val books = selectedItems
				// Never silently classify only a subset when the list changed during selection.
				if (ids.isEmpty() || books.map { it.id }.toSet() != ids) {
					Snackbar.make(requireViewBinding().recyclerView,
						R.string.tsubaki_native_batch_selection_changed, Snackbar.LENGTH_SHORT).show()
				} else {
					router.showFavoriteDialog(books)
					mode?.finish()
				}
				true
			}
			R.id.action_remove -> {
				showDeletionConfirm(selectedItemsIds, mode)
				true
			}

			else -> super.onActionItemClicked(controller, mode, item)
		}
	}

	private fun showDeletionConfirm(ids: Set<Long>, mode: ActionMode?) {
		showConfirmDialog(
			context = context ?: return,
			icon = R.drawable.ic_delete,
			title = getString(R.string.delete_manga),
			message = getString(R.string.text_delete_local_manga_batch),
			confirmLabel = getString(R.string.delete),
			destructive = true,
		) {
			viewModel.delete(ids)
			mode?.finish()
		}
	}

	private fun onItemRemoved() {
		Snackbar.make(
			requireViewBinding().recyclerView,
			R.string.removal_completed,
			Snackbar.LENGTH_SHORT,
		).show()
	}
}
