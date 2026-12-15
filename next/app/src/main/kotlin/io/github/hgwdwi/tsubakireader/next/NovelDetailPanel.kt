package io.github.hgwdwi.tsubakireader.next

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.ui.text.style.TextOverflow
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.hgwdwi.tsubakireader.next.source.NovelDetail

@Composable
internal fun NovelDetailPanel(
    detail: NovelDetail,
    sourceName: String,
    chapterCount: Int,
    isFavorite: Boolean,
    onFavorite: () -> Unit,
    resumeChapterTitle: String? = null,
    hasReadingProgress: Boolean = false,
    onRead: (() -> Unit)? = null,
) {
    var descriptionExpanded by remember(detail.title) { mutableStateOf(false) }
    val description = detail.description?.trim().orEmpty()

    Column(modifier = Modifier.fillMaxWidth().testTag("novel-detail-panel")) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Top
            ) {
                val cover = detail.coverUrl?.takeIf(String::isNotBlank)
                if (cover == null) {
                    DetailCoverFallback(
                        modifier = Modifier.width(116.dp).height(164.dp)
                            .testTag("novel-detail-cover-placeholder")
                    )
                } else {
                    AsyncImage(
                        model = cover,
                        contentDescription = detail.title + "封面",
                        modifier = Modifier.width(116.dp).height(164.dp)
                            .testTag("novel-detail-cover"),
                        contentScale = ContentScale.Crop
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Text(
                        detail.title,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 3, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("novel-detail-title")
                    )
                    detail.author?.takeIf(String::isNotBlank)?.let {
                        Text("作者：$it", style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.testTag("novel-detail-author"))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        DetailMetaChip("小说")
                        if (chapterCount > 0) DetailMetaChip("$chapterCount 章")
                        if (sourceName.isNotBlank()) DetailMetaChip(sourceName)
                    }
                }
            }

            FilledTonalButton(
                onClick = onFavorite,
                modifier = Modifier.testTag("novel-detail-favorite")
            ) {
                Text(if (isFavorite) "已加入书架" else "加入书架")
            }
            if (onRead != null && resumeChapterTitle != null) {
                Button(onClick = onRead, modifier = Modifier.fillMaxWidth().testTag("novel-detail-resume")) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    Column(Modifier.padding(start = 8.dp).weight(1f)) {
                        Text(if (hasReadingProgress) "继续阅读" else "开始阅读")
                        Text(resumeChapterTitle, style = MaterialTheme.typography.labelSmall,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (description.isNotBlank()) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("简介", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        description,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = if (descriptionExpanded) Int.MAX_VALUE else 4,
                        modifier = Modifier.testTag("novel-detail-description")
                    )
                    if (description.length > 120) {
                        TextButton(
                            onClick = { descriptionExpanded = !descriptionExpanded },
                            modifier = Modifier.testTag("novel-detail-description-toggle")
                        ) {
                            Text(if (descriptionExpanded) "收起简介" else "展开简介")
                        }
                    }
                }
            }


        }
    }
}
