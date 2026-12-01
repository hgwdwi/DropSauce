package org.koitharu.kotatsu.search.ui.multi

import androidx.annotation.StringRes
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.koitharu.kotatsu.R
import org.koitharu.kotatsu.core.nav.router
import org.koitharu.kotatsu.search.domain.SearchFailure

@StringRes
internal fun SearchFailure.labelRes(): Int = when (this) {
    SearchFailure.CANCELLED -> R.string.rc39b_cancelled
    SearchFailure.TIMEOUT -> R.string.rc39b_timeout
    SearchFailure.DNS -> R.string.rc39b_dns
    SearchFailure.CONNECTION -> R.string.rc39b_connection
    SearchFailure.TLS -> R.string.rc39b_tls
    SearchFailure.PROXY -> R.string.rc39b_proxy
    SearchFailure.AUTHENTICATION -> R.string.rc39b_auth
    SearchFailure.INTERACTIVE -> R.string.rc39b_interactive
    SearchFailure.FORBIDDEN -> R.string.rc39b_forbidden
    SearchFailure.RATE_LIMIT -> R.string.rc39b_rate
    SearchFailure.NOT_FOUND -> R.string.rc39b_not_found
    SearchFailure.SERVER -> R.string.rc39b_server
    SearchFailure.PARSE -> R.string.rc39b_parse
    SearchFailure.UNSUPPORTED -> R.string.rc39b_unsupported
    SearchFailure.IO -> R.string.rc39b_io
    SearchFailure.UNKNOWN -> R.string.rc39b_unknown
}

internal fun showSearchFailure(activity: SearchActivity, model: SearchViewModel, section: SearchResultsListModel) {
    val error = section.error ?: return
    val failure = SearchFailure.classify(error)
    val alternatives = model.successfulAlternativeSections(section)
    val dialog = MaterialAlertDialogBuilder(activity)
        .setTitle(section.getTitle(activity))
        .setMessage(activity.getString(failure.labelRes()) + "\n\n" + activity.getString(R.string.rc39b_note))
        .setNegativeButton(android.R.string.cancel, null)
    if (failure != SearchFailure.CANCELLED) {
        dialog.setPositiveButton(R.string.retry) { _, _ -> model.retrySource(section) }
    }
    if (alternatives.isNotEmpty()) {
        dialog.setNeutralButton(R.string.rc39b_alternatives) { _, _ ->
            val current = model.successfulAlternativeSections(section)
            if (current.isEmpty()) return@setNeutralButton
            MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.rc39b_alternatives)
                .setItems(current.map { activity.getString(R.string.rc39b_candidate, it.getTitle(activity), it.list.size) }.toTypedArray()) { _, index ->
                    val selected = current[index]
                    if (selected.listFilter == null) activity.router.openSearch(selected.source, model.query)
                    else activity.router.openList(selected.source, selected.listFilter, selected.sortOrder)
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }
    dialog.show()
}
