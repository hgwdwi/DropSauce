package org.koitharu.kotatsu.local.ui

import android.os.Bundle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.koitharu.kotatsu.R
import org.koitharu.kotatsu.core.ui.ComposeAlertDialogFragment
import org.koitharu.kotatsu.core.ui.dialog.DialogCornerAction
import org.koitharu.kotatsu.core.ui.dialog.ExpressiveDialogCard

/** Explicit routing: saved local books or saved online metadata, never a remote search. */
class LibrarySearchDialog : ComposeAlertDialogFragment() {

    @Composable
    override fun Content() {
        var query by rememberSaveable {
            mutableStateOf(arguments?.getString(ARG_QUERY).orEmpty().take(MAX_QUERY))
        }
        ExpressiveDialogCard(
            icon = null,
            title = stringResource(R.string.tsubaki_library_search),
            cornerAction = DialogCornerAction(
                icon = painterResource(R.drawable.ic_close),
                label = stringResource(android.R.string.cancel),
                onClick = ::dismiss,
            ),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.tsubaki_library_search_notice))
                OutlinedTextField(value = query, onValueChange = { query = it.take(MAX_QUERY) },
                    label = { Text(stringResource(R.string.search)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                Button(onClick = { finish(LOCAL, query) }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.tsubaki_library_search_local))
                }
                Button(onClick = { finish(ONLINE, query) }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.tsubaki_library_search_online))
                }
                TextButton(onClick = { finish(LOCAL_FILTER, "") }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.tsubaki_library_local_filter))
                }
            }
        }
    }

    private fun finish(scope: String, query: String) {
        val manager = parentFragmentManager
        if (manager.isStateSaved || manager.isDestroyed) return
        dismissNow()
        manager.setFragmentResult(RESULT, Bundle().apply {
            putString(ARG_SCOPE, scope)
            putString(ARG_QUERY, query.trim().take(MAX_QUERY))
        })
    }

    companion object {
        const val TAG = "library-scoped-search"
        const val RESULT = "library-scoped-search-result"
        const val ARG_SCOPE = "scope"
        const val ARG_QUERY = "query"
        const val LOCAL = "local"
        const val ONLINE = "online"
        const val LOCAL_FILTER = "local-filter"
        const val MAX_QUERY = 128

        fun newInstance(query: String?) = LibrarySearchDialog().apply {
            arguments = Bundle().apply { putString(ARG_QUERY, query.orEmpty().take(MAX_QUERY)) }
        }
    }
}
