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
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.hgwdwi.tsubakireader.next.source.MangaDetail

@Composable
internal fun MangaDetailPanel(
    detail: MangaDetail,
    isFavorite: Boolean,
    onFavorite: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth().testTag("manga-detail-panel")) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top
            ) {
                detail.coverUrl?.takeIf(String::isNotBlank)?.let { cover ->
                    AsyncImage(
                        model = cover,
                        contentDescription = detail.title + "封面",
                        modifier = Modifier.width(104.dp).height(148.dp).testTag("manga-detail-cover"),
                        contentScale = ContentScale.Crop
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(detail.title, style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.testTag("manga-detail-title"))
                    detail.author?.takeIf(String::isNotBlank)?.let {
                        Text("作者：$it", style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.testTag("manga-detail-author"))
                    }
                    detail.artist?.takeIf(String::isNotBlank)?.let {
                        Text("画师：$it", style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.testTag("manga-detail-artist"))
                    }
                    detail.status?.takeIf(String::isNotBlank)?.let {
                        Text("状态：$it", style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.testTag("manga-detail-status"))
                    }
                    if (detail.genres.isNotEmpty()) {
                        Text("题材：${detail.genres.joinToString("、")}",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.testTag("manga-detail-genres"))
                    }
                }
            }
            if (detail.alternativeTitles.isNotEmpty()) {
                Text("别名：${detail.alternativeTitles.joinToString("、")}",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.testTag("manga-detail-alternative-titles"))
            }
            detail.description?.takeIf(String::isNotBlank)?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag("manga-detail-description"))
            }
            TextButton(onClick = onFavorite, modifier = Modifier.testTag("manga-detail-favorite")) {
                Text(if (isFavorite) "取消收藏" else "加入书架")
            }
        }
    }
}
