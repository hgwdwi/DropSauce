package io.github.hgwdwi.tsubakireader.next

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Button
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.hgwdwi.tsubakireader.next.source.MangaDetail

/**
 * Mihon-inspired manga info header: cover and metadata first, action row second,
 * then description/tags. The source model and library callbacks are untouched.
 */
@Composable
internal fun MangaDetailPanel(
    detail: MangaDetail,
    isFavorite: Boolean,
    onFavorite: () -> Unit,
    sourceName: String = "",
    chapterCount: Int = 0,
    onBack: (() -> Unit)? = null,
    resumeChapterTitle: String? = null,
    hasReadingProgress: Boolean = false,
    onRead: (() -> Unit)? = null,
) {
    var descriptionExpanded by remember(detail.title) { mutableStateOf(false) }
    val description = detail.description?.trim().orEmpty()

    Column(
        modifier = Modifier.fillMaxWidth().testTag("manga-detail-panel"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (onBack != null) {
            TextButton(onClick = onBack, modifier = Modifier.testTag("manga-detail-back")) {
                Icon(Icons.Filled.ArrowBack, contentDescription = null)
                Text("返回搜索")
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.Top,
        ) {
            val cover = detail.coverUrl?.takeIf(String::isNotBlank)
            if (cover == null) {
                DetailCoverFallback(
                    modifier = Modifier.width(116.dp).height(164.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .testTag("manga-detail-cover-placeholder"),
                )
            } else {
                AsyncImage(
                    model = cover,
                    contentDescription = detail.title + "封面",
                    modifier = Modifier.width(116.dp).height(164.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .testTag("manga-detail-cover"),
                    contentScale = ContentScale.Crop,
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    detail.title,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("manga-detail-title"),
                )
                detail.author?.takeIf(String::isNotBlank)?.let {
                    Text("作者：$it", style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.testTag("manga-detail-author"))
                }
                detail.artist?.takeIf(String::isNotBlank)?.let {
                    Text("画师：$it", style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.testTag("manga-detail-artist"))
                }
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    detail.status?.takeIf(String::isNotBlank)?.let {
                        DetailMetaChip(it, modifier = Modifier.testTag("manga-detail-status"))
                    }
                    if (chapterCount > 0) DetailMetaChip("$chapterCount 章")
                    if (sourceName.isNotBlank()) DetailMetaChip(sourceName)
                }
                if (detail.genres.isNotEmpty()) {
                    Text(
                        detail.genres.take(4).joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("manga-detail-genres"),
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalButton(
                onClick = onFavorite,
                modifier = Modifier.testTag("manga-detail-favorite"),
            ) {
                Icon(
                    imageVector = if (isFavorite) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                    contentDescription = null,
                )
                Text(if (isFavorite) "已加入书架" else "加入书架")
            }
            detail.alternativeTitles.firstOrNull()?.takeIf(String::isNotBlank)?.let {
                Text(
                    "又名：$it",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).testTag("manga-detail-alternative-titles"),
                )
            }
        }

        if (onRead != null && resumeChapterTitle != null) {
            Button(
                onClick = onRead,
                modifier = Modifier.fillMaxWidth().testTag("manga-detail-resume"),
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                Column(Modifier.padding(start = 8.dp).weight(1f)) {
                    Text(if (hasReadingProgress) "继续阅读" else "开始阅读")
                    Text(resumeChapterTitle, style = MaterialTheme.typography.labelSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        if (description.isNotBlank()) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("简介", style = MaterialTheme.typography.titleSmall)
                Text(
                    description,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = if (descriptionExpanded) Int.MAX_VALUE else 4,
                    modifier = Modifier.testTag("manga-detail-description"),
                )
                if (description.length > 120) {
                    TextButton(
                        onClick = { descriptionExpanded = !descriptionExpanded },
                        modifier = Modifier.testTag("manga-detail-description-toggle"),
                    ) {
                        Text(if (descriptionExpanded) "收起" else "展开")
                    }
                }
            }
        }
        HorizontalDivider()
    }
}
