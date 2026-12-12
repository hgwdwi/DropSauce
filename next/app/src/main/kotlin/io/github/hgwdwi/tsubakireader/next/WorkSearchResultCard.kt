package io.github.hgwdwi.tsubakireader.next

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage

@Composable
internal fun WorkSearchResultCard(
    familyLabel: String,
    title: String,
    author: String?,
    latestChapter: String?,
    coverUrl: String?,
    cardTestTag: String,
    openTestTag: String,
    openLabel: String,
    enabled: Boolean,
    onOpen: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth().testTag(cardTestTag)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val cover = coverUrl?.takeIf(String::isNotBlank)
            if (cover == null) {
                DetailCoverFallback(
                    modifier = Modifier.width(76.dp).height(108.dp)
                        .testTag("$cardTestTag-cover-placeholder")
                )
            } else {
                AsyncImage(
                    model = cover,
                    contentDescription = "$title 封面",
                    modifier = Modifier.width(76.dp).height(108.dp)
                        .testTag("$cardTestTag-cover"),
                    contentScale = ContentScale.Crop
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                DetailMetaChip(familyLabel)
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    author?.takeIf(String::isNotBlank)?.let { "作者：$it" } ?: "作者未知",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                latestChapter?.takeIf(String::isNotBlank)?.let {
                    Text(
                        "最新：$it",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TextButton(
                    onClick = onOpen,
                    enabled = enabled,
                    modifier = Modifier.align(Alignment.End).testTag(openTestTag)
                ) {
                    Text(openLabel)
                }
            }
        }
    }
}
