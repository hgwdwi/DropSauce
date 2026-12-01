package org.koitharu.kotatsu.reader.ui

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import org.koitharu.kotatsu.R
import org.koitharu.kotatsu.core.prefs.ReaderMode
import org.koitharu.kotatsu.core.ui.dialog.DialogCornerAction
import org.koitharu.kotatsu.core.ui.dialog.ExpressiveDialogCard
import org.koitharu.kotatsu.core.ui.dialog.showComposeDialog

internal object ComicQuickNavigation {
    fun pageIndex(input: String, total: Int): Int? =
        input.trim().toIntOrNull()?.takeIf { it in 1..total }?.minus(1)

    fun initialPageText(currentPage: Int, total: Int): String =
        if (total > 0) (currentPage.coerceIn(0, total - 1) + 1).toString() else ""

    fun show(
        context: Context,
        title: String,
        currentPage: Int,
        total: Int,
        mode: ReaderMode,
        onPage: (Int) -> Unit,
        onMode: (ReaderMode) -> Unit,
    ) = showComposeDialog(context) { dismiss ->
        var page by remember { mutableStateOf((currentPage.coerceIn(0, total - 1) + 1).toString()) }
        val index = pageIndex(page, total)
        ExpressiveDialogCard(
            icon = null,
            title = stringResource(R.string.tsubaki_comic_navigation),
            cornerAction = DialogCornerAction(
                icon = painterResource(R.drawable.ic_close),
                label = stringResource(android.R.string.cancel),
                onClick = dismiss,
            ),
            content = {
                Column {
                    ReaderPositionHeader(title, stringResource(R.string.tsubaki_comic_page_current, if (total > 0) currentPage.coerceIn(0, total - 1) + 1 else 0, total.coerceAtLeast(0)))
                    OutlinedTextField(
                        value = page,
                        onValueChange = { page = it.filter(Char::isDigit).take(10) },
                        label = { Text(stringResource(R.string.tsubaki_comic_page_target)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true, isError = index == null, modifier = Modifier.fillMaxWidth(),
                    )
                    if (index == null) Text(stringResource(R.string.tsubaki_comic_page_invalid, total),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    ReaderActionRow {
                        TextButton(enabled = total > 0, onClick = { page = "1" }) {
                            Text(stringResource(R.string.tsubaki_comic_first_page))
                        }
                        TextButton(enabled = total > 0, onClick = { page = total.toString() }) {
                            Text(stringResource(R.string.tsubaki_comic_last_page))
                        }
                        androidx.compose.material3.Button(enabled = index != null, onClick = {
                            index?.let { dismiss(); onPage(it) }
                        }) { Text(stringResource(R.string.tsubaki_epub_position_jump)) }
                    }
                    Text(stringResource(R.string.tsubaki_comic_original_page_notice),
                        style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.tsubaki_comic_layout), style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() })
                    listOf(
                        ReaderMode.STANDARD to R.string.standard,
                        ReaderMode.REVERSED to R.string.r_to_l,
                        ReaderMode.VERTICAL to R.string.vertical,
                        ReaderMode.WEBTOON to R.string.webtoon,
                    ).forEach { (value, label) ->
                        TextButton(enabled = value != mode, onClick = { dismiss(); onMode(value) },
                            modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(label))
                            if (value == mode) Text(" · " + stringResource(R.string.tsubaki_comic_current_layout))
                        }
                    }
                }
            },
        )
    }
}
