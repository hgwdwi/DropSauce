package org.koitharu.kotatsu.reader.ui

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
internal fun ReaderActionRow(content: @Composable () -> Unit) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(dimensionResource(R.dimen.library_space_compact)),
        verticalArrangement = Arrangement.spacedBy(dimensionResource(R.dimen.library_space_compact)),
    ) { content() }
}

/** Chapter/page context, using the active reader palette rather than fixed app colors. */
@Composable
internal fun ReaderPositionHeader(title: String, position: String? = null) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(dimensionResource(R.dimen.library_space_compact)),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() })
        if (position != null) Text(position, style = MaterialTheme.typography.labelMedium)
    }
}
