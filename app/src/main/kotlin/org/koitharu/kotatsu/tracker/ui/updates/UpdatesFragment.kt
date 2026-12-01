package org.koitharu.kotatsu.tracker.ui.updates

import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import androidx.appcompat.view.ActionMode
import android.os.Bundle
import org.koitharu.kotatsu.databinding.FragmentListBinding
import androidx.core.view.MenuProvider
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.koitharu.kotatsu.core.util.ext.addMenuProvider
import androidx.fragment.app.viewModels
import dagger.hilt.android.AndroidEntryPoint
import org.koitharu.kotatsu.R
import org.koitharu.kotatsu.core.ui.list.ListSelectionController
import org.koitharu.kotatsu.list.ui.MangaListFragment

@AndroidEntryPoint
class UpdatesFragment : MangaListFragment() {

	override val viewModel by viewModels<UpdatesViewModel>()
	override val isSwipeRefreshEnabled = false

	override fun onViewBindingCreated(binding: FragmentListBinding, savedInstanceState: Bundle?) {
		super.onViewBindingCreated(binding, savedInstanceState)
		addMenuProvider(object : MenuProvider {
			override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) {
				menuInflater.inflate(R.menu.opt_rc32_updates, menu)
			}

			override fun onMenuItemSelected(menuItem: MenuItem): Boolean = when (menuItem.itemId) {
				R.id.action_rc32_updates_filter -> {
					val choices = UpdatesDisplayFilter.entries
					MaterialAlertDialogBuilder(requireContext())
						.setTitle(R.string.rc32_updates_filter)
						.setSingleChoiceItems(choices.map { getString(it.label) }.toTypedArray(),
							choices.indexOf(viewModel.displayFilter.value)) { dialog, index ->
							selectionController?.clear()
							viewModel.displayFilter.value = choices[index]
							dialog.dismiss()
						}
						.setNegativeButton(android.R.string.cancel, null).show()
					true
				}
				R.id.action_rc32_updates_order -> {
					val choices = UpdatesDisplayOrder.entries
					MaterialAlertDialogBuilder(requireContext())
						.setTitle(R.string.rc32_updates_order)
						.setSingleChoiceItems(choices.map { getString(it.label) }.toTypedArray(),
							choices.indexOf(viewModel.displayOrder.value)) { dialog, index ->
							selectionController?.clear()
							viewModel.displayOrder.value = choices[index]
							dialog.dismiss()
						}
						.setNegativeButton(android.R.string.cancel, null).show()
					true
				}
				else -> false
			}
		})
	}

	override fun onScrolledToEnd() = Unit

	override fun onCreateActionMode(
		controller: ListSelectionController,
		menuInflater: MenuInflater,
		menu: Menu
	): Boolean {
		menuInflater.inflate(R.menu.mode_updates, menu)
		return super.onCreateActionMode(controller, menuInflater, menu)
	}

	override fun onActionItemClicked(controller: ListSelectionController, mode: ActionMode?, item: MenuItem): Boolean {
		return when (item.itemId) {
			R.id.action_remove -> {
				viewModel.remove(controller.snapshot())
				mode?.finish()
				true
			}

			else -> super.onActionItemClicked(controller, mode, item)
		}
	}
}
