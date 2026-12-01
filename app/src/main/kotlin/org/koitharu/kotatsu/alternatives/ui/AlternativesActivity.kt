package org.koitharu.kotatsu.alternatives.ui

import android.os.Bundle
import android.view.View
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.koitharu.kotatsu.alternatives.domain.ChapterSwitchUseCase
import org.koitharu.kotatsu.alternatives.domain.ChapterSwitchMatcher
import org.koitharu.kotatsu.core.nav.ReaderIntent
import org.koitharu.kotatsu.reader.ui.ReaderState
import androidx.activity.viewModels
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import coil3.ImageLoader
import dagger.hilt.android.AndroidEntryPoint
import org.koitharu.kotatsu.R
import org.koitharu.kotatsu.core.util.ext.roundTopCorners
import org.koitharu.kotatsu.core.exceptions.resolve.SnackbarErrorObserver
import org.koitharu.kotatsu.core.model.getTitle
import org.koitharu.kotatsu.core.nav.router
import org.koitharu.kotatsu.core.ui.BaseActivity
import org.koitharu.kotatsu.core.ui.BaseListAdapter
import org.koitharu.kotatsu.core.ui.dialog.showConfirmDialog
import org.koitharu.kotatsu.core.ui.list.OnListItemClickListener
import org.koitharu.kotatsu.core.util.ext.consumeAllSystemBarsInsets
import org.koitharu.kotatsu.core.util.ext.observe
import org.koitharu.kotatsu.core.util.ext.observeEvent
import org.koitharu.kotatsu.core.util.ext.systemBarsInsets
import org.koitharu.kotatsu.databinding.ActivityAlternativesBinding
import org.koitharu.kotatsu.list.ui.adapter.ListItemType
import org.koitharu.kotatsu.list.ui.adapter.ListStateHolderListener
import org.koitharu.kotatsu.list.ui.adapter.TypedListSpacingDecoration
import org.koitharu.kotatsu.list.ui.adapter.buttonFooterAD
import org.koitharu.kotatsu.list.ui.adapter.emptyStateListAD
import org.koitharu.kotatsu.list.ui.adapter.loadingFooterAD
import org.koitharu.kotatsu.list.ui.adapter.loadingStateAD
import org.koitharu.kotatsu.list.ui.model.ListModel
import org.koitharu.kotatsu.parsers.model.Manga
import javax.inject.Inject

@AndroidEntryPoint
class AlternativesActivity : BaseActivity<ActivityAlternativesBinding>(),
	ListStateHolderListener,
	OnListItemClickListener<MangaAlternativeModel> {

	@Inject
	lateinit var coil: ImageLoader

	private val viewModel by viewModels<AlternativesViewModel>()

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		setContentView(ActivityAlternativesBinding.inflate(layoutInflater))
		setDisplayHomeAsUp(isEnabled = true, showUpAsClose = false)
		viewBinding.collapsingToolbarLayout.subtitle = null
		val listAdapter = BaseListAdapter<ListModel>()
			.addDelegate(ListItemType.MANGA_LIST_DETAILED, alternativeAD(coil, this, this))
			.addDelegate(ListItemType.STATE_EMPTY, emptyStateListAD(null))
			.addDelegate(ListItemType.FOOTER_LOADING, loadingFooterAD())
			.addDelegate(ListItemType.STATE_LOADING, loadingStateAD())
			.addDelegate(ListItemType.FOOTER_BUTTON, buttonFooterAD(this))
		with(viewBinding.recyclerView) {
			roundTopCorners(
				radius = resources.getDimension(R.dimen.tile_corner),
				extraInset = resources.getDimensionPixelOffset(R.dimen.list_spacing_normal),
			)
			setHasFixedSize(true)
			addItemDecoration(TypedListSpacingDecoration(context, addHorizontalPadding = false))
			adapter = listAdapter
		}

		viewModel.onError.observeEvent(this, SnackbarErrorObserver(viewBinding.recyclerView, null))
		viewModel.list.observe(this, listAdapter)
		viewModel.onSwitchPreview.observeEvent(this, ::showSwitchPreview)
		viewModel.onMigrated.observeEvent(this) {
			Toast.makeText(this, R.string.migration_completed, Toast.LENGTH_SHORT).show()
			router.openDetails(it)
			finishAfterTransition()
		}
	}

	override fun onApplyWindowInsets(
		v: View,
		insets: WindowInsetsCompat
	): WindowInsetsCompat {
		val barsInsets = insets.systemBarsInsets
		viewBinding.recyclerView.updatePadding(
			left = barsInsets.left,
			right = barsInsets.right,
			bottom = barsInsets.bottom,
		)
		viewBinding.appbar.updatePadding(
			left = barsInsets.left,
			right = barsInsets.right,
			top = barsInsets.top,
		)
		return insets.consumeAllSystemBarsInsets()
	}

	override fun onItemClick(item: MangaAlternativeModel, view: View) {
		when (view.id) {
			R.id.chip_source -> router.openSearch(item.manga.source, viewModel.manga.title)
			R.id.button_migrate -> chooseSwitch(item.manga)
			else -> router.openDetails(item.manga)
		}
	}

	override fun onRetryClick(error: Throwable) = viewModel.retry()

	override fun onEmptyActionClick() = Unit

	override fun onFooterButtonClick() = Unit

	private fun chooseSwitch(target: Manga) {
		MaterialAlertDialogBuilder(this)
			.setTitle(R.string.rc38c_switch_title)
			.setItems(arrayOf(getString(R.string.rc38c_preview), getString(R.string.manga_migration))) { _, index ->
				if (index == 0) viewModel.previewSwitch(target) else confirmMigration(target)
			}
			.show()
	}

	private fun showSwitchPreview(result: ChapterSwitchUseCase.Preview) {
		val dialog = MaterialAlertDialogBuilder(this).setTitle(R.string.rc38c_switch_title)
		if (result is ChapterSwitchUseCase.Preview.Ready) {
			val confidence = getString(when (result.confidence) {
				ChapterSwitchMatcher.Confidence.TITLE_AND_NUMBER -> R.string.rc38c_title_number
				ChapterSwitchMatcher.Confidence.TITLE -> R.string.rc38c_title_only
				ChapterSwitchMatcher.Confidence.VOLUME_AND_NUMBER -> R.string.rc38c_volume_number
			})
			val oldLabel = result.original.title?.takeIf { it.isNotBlank() }
				?: result.original.numberString() ?: "—"
			val newLabel = result.chapter.title?.takeIf { it.isNotBlank() }
				?: result.chapter.numberString() ?: "—"
			val message = getString(R.string.rc38c_match_preview, oldLabel, newLabel, confidence) +
				if (result.targetHasHistory) "\n\n" + getString(R.string.rc38c_target_history) else ""
			dialog.setMessage(message)
				.setPositiveButton(R.string.rc38c_preview) { _, _ ->
					router.openReader(ReaderIntent.Builder(this)
						.manga(result.target).branch(result.chapter.branch)
						.state(ReaderState(result.chapter.id, 0, 0)).peek().incognito().build())
				}
				.setNeutralButton(R.string.rc38c_details) { _, _ -> router.openDetails(result.target) }
				.setNegativeButton(android.R.string.cancel, null)
		} else {
			val message = when (result) {
				ChapterSwitchUseCase.Preview.NoHistory -> R.string.rc38c_no_history
				ChapterSwitchUseCase.Preview.OriginalUnavailable -> R.string.rc38c_original_missing
				ChapterSwitchUseCase.Preview.DifferentWork -> R.string.rc38c_work_mismatch
				ChapterSwitchUseCase.Preview.NoMatch -> R.string.rc38c_no_match
				ChapterSwitchUseCase.Preview.Ambiguous -> R.string.rc38c_ambiguous
				is ChapterSwitchUseCase.Preview.Ready -> error("Handled above")
			}
			dialog.setMessage(message).setPositiveButton(android.R.string.ok, null)
		}
		dialog.show()
	}

	private fun confirmMigration(target: Manga) {
		showConfirmDialog(
			context = this,
			icon = R.drawable.ic_swap,
			title = getString(R.string.manga_migration),
			message = getString(
				R.string.migrate_confirmation,
				viewModel.manga.title,
				viewModel.manga.source.getTitle(this),
				target.title,
				target.source.getTitle(this),
			),
			confirmLabel = getString(R.string.migrate),
		) {
			viewModel.migrate(target)
		}
	}
}
