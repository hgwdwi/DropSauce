package io.github.hgwdwi.tsubakireader.next

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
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
import io.github.hgwdwi.tsubakireader.next.source.MangaDetail

@Composable
internal fun MangaDetailPanel(
    detail: MangaDetail,
    isFavorite: Boolean,
    onFavorite: () -> Unit,
    sourceName: String = "",
    chapterCount: Int = 0
) {
    var descriptionExpanded by remember(detail.title) { mutableStateOf(false) }
    val description = detail.description?.trim().orEmpty()

    Card(modifier = Modifier.fillMaxWidth().testTag("manga-detail-panel")) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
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
                            .testTag("manga-detail-cover-placeholder")
                    )
                } else {
                    AsyncImage(
                        model = cover,
                        contentDescription = detail.title + "封面",
                        modifier = Modifier.width(116.dp).height(164.dp)
                            .testTag("manga-detail-cover"),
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
                        modifier = Modifier.testTag("manga-detail-title")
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
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        detail.status?.takeIf(String::isNotBlank)?.let {
                            DetailMetaChip(
                                it,
                                modifier = Modifier.testTag("manga-detail-status")
                            )
                        }
                        if (chapterCount > 0) DetailMetaChip("$chapterCount 章")
                        if (sourceName.isNotBlank()) DetailMetaChip(sourceName)
                    }
                }
            }

            if (detail.genres.isNotEmpty()) {
                Column(
                    modifier = Modifier.testTag("manga-detail-genres"),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text("题材", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        detail.genres.take(20).forEach { genre -> DetailMetaChip(genre) }
                    }
                }
            }

            if (detail.alternativeTitles.isNotEmpty()) {
                Text(
                    "又名：${detail.alternativeTitles.take(12).joinToString("、")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("manga-detail-alternative-titles")
                )
            }

            if (description.isNotBlank()) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("简介", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        description,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = if (descriptionExpanded) Int.MAX_VALUE else 4,
                        modifier = Modifier.testTag("manga-detail-description")
                    )
                    if (description.length > 120) {
                        TextButton(
                            onClick = { descriptionExpanded = !descriptionExpanded },
                            modifier = Modifier.testTag("manga-detail-description-toggle")
                        ) {
                            Text(if (descriptionExpanded) "收起简介" else "展开简介")
                        }
                    }
                }
            }

            Button(
                onClick = onFavorite,
                modifier = Modifier.fillMaxWidth().testTag("manga-detail-favorite")
            ) {
                Text(if (isFavorite) "★ 已加入书架 · 取消收藏" else "＋ 加入书架")
            }
        }
    }
}
