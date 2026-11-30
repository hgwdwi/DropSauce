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
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import androidx.appcompat.app.AlertDialog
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
import org.koitharu.kotatsu.local.data.LocalShelf
import org.koitharu.kotatsu.filter.ui.FilterCoordinator
import org.koitharu.kotatsu.list.ui.MangaListFragment
import org.koitharu.kotatsu.remotelist.ui.MangaSearchMenuProvider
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
		addMenuProvider(LocalListMenuProvider(this, this::onEmptyActionClick, this::showNovelSeries))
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
		addMenuProvider(MangaSearchMenuProvider(filterCoordinator, viewModel, activity))
		viewModel.onMangaRemoved.observeEvent(viewLifecycleOwner) { onItemRemoved() }
	}

	private var seriesLoading = false

	private fun showNovelSeries() {
		if (seriesLoading) return
		seriesLoading = true
		viewLifecycleOwner.lifecycleScope.launch {
			try {
				val groups = viewModel.loadNovelSeries()
				if (!isAdded || view == null) return@launch
				val builder = AlertDialog.Builder(requireContext())
					.setTitle(R.string.tsubaki_novel_series)
					.setNegativeButton(android.R.string.cancel, null)
				if (groups.isEmpty()) {
					builder.setMessage(R.string.tsubaki_novel_series_empty)
				} else {
					val labels = groups.map { getString(R.string.tsubaki_novel_series_count, it.name, it.volumes.size) }.toTypedArray()
					builder.setItems(labels) { _, which ->
						val group = groups[which]
						val volumes = group.volumes.map { entry ->
							val progress = entry.item.progress?.let { getString(R.string.tsubaki_novel_volume_progress, it) }
								?: getString(R.string.tsubaki_novel_volume_unread)
							entry.title + " · " + progress
						}.toTypedArray()
						AlertDialog.Builder(requireContext()).setTitle(group.name)
							.setItems(volumes) { _, index -> router.openDetails(group.volumes[index].item.manga) }
							.setNegativeButton(android.R.string.cancel, null).show()
					}
				}
				builder.show()
			} catch (e: CancellationException) {
				throw e
			} catch (_: Exception) {
				view?.let { Snackbar.make(it, R.string.tsubaki_novel_series_error, Snackbar.LENGTH_SHORT).show() }
			} finally {
				seriesLoading = false
			}
		}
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
