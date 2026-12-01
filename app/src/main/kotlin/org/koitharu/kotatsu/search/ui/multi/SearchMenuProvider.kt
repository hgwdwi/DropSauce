package org.koitharu.kotatsu.search.ui.multi

import android.app.Activity
import org.koitharu.kotatsu.legado.LegadoSourcesDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.koitharu.kotatsu.core.model.getTitle
import org.koitharu.kotatsu.search.domain.SourceHealthState
import java.text.NumberFormat
import android.os.Build
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import org.koitharu.kotatsu.core.ui.menu.MenuPopup
import androidx.core.view.MenuProvider
import org.koitharu.kotatsu.R
import org.koitharu.kotatsu.core.nav.router
import org.koitharu.kotatsu.core.util.ext.adjustPopupMenuIcons
import org.koitharu.kotatsu.core.util.ext.setOptionalIconsVisibleCompat
import org.koitharu.kotatsu.search.domain.SearchKind

class SearchMenuProvider(
	private val activity: SearchActivity,
	private val viewModel: SearchViewModel,
) : MenuProvider {

	override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) {
		menuInflater.inflate(R.menu.opt_search_kind, menu)
	}

	override fun onMenuItemSelected(menuItem: MenuItem): Boolean {
		if (menuItem.itemId == R.id.action_search_kind) {
			// Shown by hand instead of as a <menu> submenu: a submenu of an action bar item pops up
			// without an anchor, so it lands and animates from the wrong spot. Every other overflow
			// in the app goes through MenuPopup on its own button.
			activity.findViewById<View>(R.id.action_search_kind)?.let(::showFilterPopup)
			return true
		}
		when (menuItem.itemId) {
			R.id.action_rc41e6_manga_search -> {
				if (viewModel.canOpenCustomMangaSearch && !activity.supportFragmentManager.isStateSaved &&
					!activity.supportFragmentManager.isDestroyed &&
					activity.supportFragmentManager.fragments.none { it is LegadoSourcesDialog }) {
					LegadoSourcesDialog.newMangaInstance(viewModel.query)
						.show(activity.supportFragmentManager, "rc41e6-custom-manga-search")
				}
				return true
			}

			R.id.action_rc38d_manga_groups -> {
				viewModel.mangaGroupSnapshot()?.let { MangaGroupsDialog(activity, it).show() }
				return true
			}

			R.id.action_rc30_legado_search -> {
				if (viewModel.canOpenLegadoSearch && !activity.supportFragmentManager.isStateSaved &&
					activity.supportFragmentManager.findFragmentByTag("rc30_legado_search") == null) {
					LegadoSourcesDialog.newInstance(viewModel.query, viewModel.nativeNovelSnapshot())
						.show(activity.supportFragmentManager, "rc30_legado_search")
				}
				return true
			}

			R.id.action_rc30_diagnostics -> {
				showDiagnostics()
				return true
			}

			R.id.action_filter_pinned_only -> {
				menuItem.isChecked = !menuItem.isChecked
				viewModel.setPinnedOnly(menuItem.isChecked)
				return true
			}

			R.id.action_filter_local_only -> {
				menuItem.isChecked = !menuItem.isChecked
				viewModel.setLocalOnly(menuItem.isChecked)
				return true
			}
		}

		val newKind = when (menuItem.itemId) {
			R.id.action_kind_simple -> SearchKind.SIMPLE
			R.id.action_kind_title -> SearchKind.TITLE
			R.id.action_kind_author -> SearchKind.AUTHOR
			R.id.action_kind_tag -> SearchKind.TAG
			else -> return false
		}
		if (newKind != viewModel.kind) {
			activity.router.openSearch(
				query = viewModel.query,
				kind = newKind,
			)
			activity.overrideSearchKindTransition()
			activity.finishAfterTransition()
		}
		return true
	}

	private fun showDiagnostics(offset: Int = 0) {
		if (activity.isFinishing || activity.isDestroyed) return
		val percent = NumberFormat.getPercentInstance()
		val date = java.text.DateFormat.getDateTimeInstance()
		val details = viewModel.healthDetails().sortedWith(
			compareByDescending<Pair<org.koitharu.kotatsu.parsers.model.MangaSource, org.koitharu.kotatsu.search.domain.SearchHealthLedger.Summary>> {
				when (it.second.health.state) {
					SourceHealthState.UNRELIABLE -> 3
					SourceHealthState.DEGRADED -> 2
					SourceHealthState.HEALTHY -> 1
					SourceHealthState.UNKNOWN -> 0
				}
			}.thenByDescending { it.second.health.consecutiveFailures }.thenBy { it.first.getTitle(activity) }
		)
		val safeOffset = if (offset in details.indices) offset else 0
		val page = details.drop(safeOffset).take(40)
		val unknown = activity.getString(R.string.rc30_health_unknown)
		val rows = page.map { (source, detail) ->
			val snapshot = detail.health
			val state = activity.getString(when (snapshot.state) {
				SourceHealthState.UNKNOWN -> R.string.rc30_health_unknown
				SourceHealthState.HEALTHY -> R.string.rc30_health_healthy
				SourceHealthState.DEGRADED -> R.string.rc30_health_degraded
				SourceHealthState.UNRELIABLE -> R.string.rc30_health_unreliable
			})
			activity.getString(R.string.rc30_health_row, source.getTitle(activity), state,
				snapshot.requests, snapshot.successRate?.let { percent.format(it) } ?: unknown,
				snapshot.meanLatencyMs?.toString() ?: "—", snapshot.timeouts, snapshot.consecutiveFailures) +
				"\n" + activity.getString(R.string.rc39a_metrics, detail.empty, detail.failed,
					detail.medianMs?.toString() ?: "—", detail.p95Ms?.toString() ?: "—",
					snapshot.lastSuccessEpochMs?.let { date.format(java.util.Date(it)) } ?: unknown) +
				(detail.lastFailure?.let { "\n" + activity.getString(R.string.rc39b_last_failure, activity.getString(it.labelRes())) } ?: "")
		}
		val header = listOf(activity.getString(R.string.rc39a_note),
			activity.getString(if (viewModel.healthPersistent) R.string.rc39a_persistent else R.string.rc39a_memory),
			if (viewModel.healthStorageFailed) activity.getString(R.string.rc39a_storage_error) else "",
			activity.getString(R.string.rc39a_page, if (page.isEmpty()) 0 else safeOffset + 1, safeOffset + page.size, details.size))
			.filter { it.isNotBlank() }.joinToString("\n\n")
		val dialog = MaterialAlertDialogBuilder(activity)
			.setTitle(R.string.rc30_diagnostics)
			.setMessage(header + "\n\n" + rows.joinToString("\n\n").ifEmpty { activity.getString(R.string.rc30_health_empty) })
			.setNegativeButton(android.R.string.cancel, null)
			.setNeutralButton(R.string.rc39a_manage) { _, _ -> manageHealth() }
		if (safeOffset + page.size < details.size) {
			dialog.setPositiveButton(R.string.rc38d_next) { _, _ -> showDiagnostics(safeOffset + page.size) }
		} else if (safeOffset > 0) {
			dialog.setPositiveButton(R.string.rc38d_first) { _, _ -> showDiagnostics() }
		} else {
			dialog.setPositiveButton(android.R.string.ok, null)
		}
		dialog.show()
	}

	private fun manageHealth() {
		val enabled = viewModel.healthPersistent
		MaterialAlertDialogBuilder(activity)
			.setTitle(R.string.rc39a_manage)
			.setMessage(R.string.rc39a_privacy)
			.setPositiveButton(if (enabled) R.string.rc39a_disable else R.string.rc39a_enable) { _, _ ->
				viewModel.setHealthPersistence(!enabled)
			}
			.setNeutralButton(R.string.rc39a_clear) { _, _ ->
				MaterialAlertDialogBuilder(activity)
					.setTitle(R.string.rc39a_clear)
					.setMessage(R.string.rc39a_confirm_clear)
					.setPositiveButton(android.R.string.ok) { _, _ -> viewModel.clearHealth() }
					.setNegativeButton(android.R.string.cancel, null).show()
			}
			.setNegativeButton(android.R.string.cancel) { _, _ -> showDiagnostics() }
			.show()
	}

	private fun showFilterPopup(anchor: View) {
		val popup = MenuPopup(anchor)
		popup.inflate(R.menu.popup_search_kind)
		popup.setForceShowIcon(true)
		val menu = popup.menu
		menu.setOptionalIconsVisibleCompat(true)
		menu.adjustPopupMenuIcons(anchor.resources)
		menu.findItem(
			when (viewModel.kind) {
				SearchKind.SIMPLE -> R.id.action_kind_simple
				SearchKind.TITLE -> R.id.action_kind_title
				SearchKind.AUTHOR -> R.id.action_kind_author
				SearchKind.TAG -> R.id.action_kind_tag
			},
		)?.isChecked = true
		menu.findItem(R.id.action_filter_pinned_only)?.run {
			isChecked = viewModel.isPinnedOnly
			// Pinned sources are not searched at all in local-only mode.
			isEnabled = !viewModel.isLocalOnly
		}
		menu.findItem(R.id.action_filter_local_only)?.isChecked = viewModel.isLocalOnly
		menu.findItem(R.id.action_rc41e6_manga_search)?.isVisible = viewModel.canOpenCustomMangaSearch
		menu.findItem(R.id.action_rc30_legado_search)?.isVisible = viewModel.canOpenLegadoSearch
		menu.findItem(R.id.action_rc38d_manga_groups)?.isVisible = viewModel.canOpenMangaGroups
		popup.setOnMenuItemClickListener(::onMenuItemSelected)
		popup.show()
	}

	private fun SearchActivity.overrideSearchKindTransition() {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
			overrideActivityTransition(
				Activity.OVERRIDE_TRANSITION_OPEN,
				R.anim.m3_fade_through_enter,
				R.anim.m3_fade_through_exit,
			)
		} else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
			@Suppress("DEPRECATION")
			overridePendingTransition(
				R.anim.m3_fade_through_enter,
				R.anim.m3_fade_through_exit,
				0,
			)
		} else {
			@Suppress("DEPRECATION")
			overridePendingTransition(
				R.anim.m3_fade_through_enter,
				R.anim.m3_fade_through_exit,
			)
		}
	}
}
