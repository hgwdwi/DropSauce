package org.koitharu.kotatsu.reader.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import org.koitharu.kotatsu.R

/** Wrap controls instead of squeezing their labels on narrow or large-font screens. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReaderActionRow(compact: Boolean = false, content: @Composable () -> Unit) {
    val spacing = dimensionResource(R.dimen.library_space_compact)
    if (compact) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(spacing),
        ) { content() }
    } else {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(spacing),
            verticalArrangement = Arrangement.spacedBy(spacing),
        ) { content() }
    }
}

/** Chapter/page context, using the active reader palette rather than fixed app colors. */
@Composable
internal fun ReaderPositionHeader(title: String, position: String? = null, maxTitleLines: Int = 2) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(dimensionResource(R.dimen.library_space_compact)),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium,
            maxLines = maxTitleLines, overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() })
        if (position != null) Text(position, style = MaterialTheme.typography.labelMedium)
    }
}
