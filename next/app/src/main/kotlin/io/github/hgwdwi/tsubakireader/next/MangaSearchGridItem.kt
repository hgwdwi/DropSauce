package io.github.hgwdwi.tsubakireader.next

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage

/**
 * Mihon-inspired comfortable-grid result tile: edge-to-edge cover, restrained title,
 * and no nested card chrome. The source engine and result identity remain unchanged.
 */
@Composable
internal fun MangaSearchGridItem(
    modifier: Modifier = Modifier,
    title: String,
    author: String?,
    latestChapter: String?,
    coverUrl: String?,
    cardTestTag: String,
    openTestTag: String,
    enabled: Boolean,
    onOpen: () -> Unit,
) {
    Column(
        modifier = modifier.testTag(cardTestTag),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(5.dp))
                .alpha(if (enabled) 1f else 0.58f)
                .testTag(openTestTag)
                .clickable(enabled = enabled, onClick = onOpen),
        ) {
            val cover = coverUrl?.takeIf(String::isNotBlank)
            if (cover == null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .testTag("$cardTestTag-cover-placeholder"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("无封面", color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelSmall)
                }
            } else {
                AsyncImage(
                    model = cover,
                    contentDescription = "$title 封面",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(androidx.compose.ui.Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.42f to Color.Black.copy(alpha = 0.08f),
                            1f to Color.Black.copy(alpha = 0.88f),
                        ),
                    )
                    .padding(horizontal = 8.dp, vertical = 7.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = title,
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        minLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = latestChapter?.takeIf(String::isNotBlank)
                            ?: author?.takeIf(String::isNotBlank)
                            ?: "打开详情",
                        color = Color.White.copy(alpha = 0.86f),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
