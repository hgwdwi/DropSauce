package io.github.hgwdwi.tsubakireader.next.data

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage

@Composable
fun LibraryControls(
    query: String, onQuery: (String) -> Unit,
    filter: LibraryFilter, onFilter: (LibraryFilter) -> Unit,
    sort: LibrarySort, onSort: (LibrarySort) -> Unit,
    categories: List<String>, category: String?, onCategory: (String?) -> Unit,
    layout: LibraryLayoutMode, onLayout: (LibraryLayoutMode) -> Unit,
    showSearch: Boolean = true, showFilters: Boolean = true
) {
    var menu by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (showSearch || showFilters) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (showSearch) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = onQuery,
                        modifier = Modifier.weight(1f).testTag("library-search"),
                        singleLine = true,
                        placeholder = { Text("搜索书架") },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = "搜索") },
                        trailingIcon = {
                            if (query.isNotBlank()) {
                                IconButton(onClick = { onQuery("") }) {
                                    Icon(Icons.Filled.Clear, contentDescription = "清除搜索")
                                }
                            }
                        }
                    )
                }
                if (showFilters) {
                    Box {
                        IconButton(
                            onClick = { menu = "filter" },
                            modifier = Modifier.testTag("library-filter-options")
                        ) {
                            Icon(Icons.Filled.FilterList, contentDescription = "筛选")
                        }
                        DropdownMenu(expanded = menu == "filter", onDismissRequest = { menu = "" }) {
                            LibraryFilter.entries.forEach { value ->
                                DropdownMenuItem(
                                    text = { Text(value.label) },
                                    onClick = { onFilter(value); menu = "" }
                                )
                            }
                        }
                    }
                    Box {
                        IconButton(
                            onClick = { menu = "sort" },
                            modifier = Modifier.testTag("library-sort-options")
                        ) {
                            Icon(Icons.Filled.Sort, contentDescription = "排序")
                        }
                        DropdownMenu(expanded = menu == "sort", onDismissRequest = { menu = "" }) {
                            LibrarySort.entries.forEach { value ->
                                DropdownMenuItem(
                                    text = { Text(value.label) },
                                    onClick = { onSort(value); menu = "" }
                                )
                            }
                        }
                    }
                    IconButton(
                        onClick = { onLayout(LibraryLayoutMode.GRID) },
                        modifier = Modifier.testTag("library-layout-grid")
                    ) {
                        Icon(
                            Icons.Filled.GridView,
                            contentDescription = "封面网格",
                            tint = if (layout == LibraryLayoutMode.GRID) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = { onLayout(LibraryLayoutMode.LIST) },
                        modifier = Modifier.testTag("library-layout-list")
                    ) {
                        Icon(
                            Icons.Filled.ViewList,
                            contentDescription = "列表",
                            tint = if (layout == LibraryLayoutMode.LIST) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        if (showFilters) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    .testTag("library-category-filters"),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = category == null,
                    onClick = { onCategory(null) },
                    label = { Text("全部") },
                    modifier = Modifier.testTag("library-category-all")
                )
                categories.forEach { value ->
                    val label = value.ifBlank { "未分类" }
                    FilterChip(
                        selected = category == value,
                        onClick = { onCategory(value) },
                        label = { Text(label) },
                        modifier = Modifier.testTag("library-category-${value.ifBlank { "uncategorized" }}")
                    )
                }
            }
        }
    }
}

enum class LibraryLayoutMode(val label: String) {
    GRID("封面网格"),
    LIST("列表")
}

fun mihonGridColumnCount(screenWidthDp: Int): Int = when {
    screenWidthDp >= 900 -> 5
    screenWidthDp >= 720 -> 4
    screenWidthDp >= 600 -> 3
    else -> 2
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryCoverCard(
    modifier: Modifier = Modifier,
    work: LibraryWork,
    available: Boolean,
    busy: Boolean,
    onOpen: (Boolean) -> Unit,
    onFavorite: () -> Unit,
    onCheck: () -> Unit = {},
    onCategory: (String) -> Unit = {},
    onDelete: () -> Unit = {},
    onAcknowledge: () -> Unit = {},
) {
    var menu by remember(work.id) { mutableStateOf(false) }
    var editing by remember(work.id) { mutableStateOf(false) }
    var removing by remember(work.id) { mutableStateOf(false) }
    var category by remember(work.id, work.category) { mutableStateOf(work.category) }
    if (editing) AlertDialog(onDismissRequest = { editing = false }, title = { Text("作品分类") },
        text = { TextField(value = category, onValueChange = { category = it.take(40) }, singleLine = true) },
        confirmButton = { TextButton(onClick = { onCategory(category.trim()); editing = false }) { Text("保存") } },
        dismissButton = { TextButton(onClick = { editing = false }) { Text("取消") } })
    if (removing) AlertDialog(onDismissRequest = { removing = false }, title = { Text("移除书架记录？") },
        text = { Text("移除此作品的收藏及书架续读记录，不删除来源或漫画缓存。") },
        confirmButton = { TextButton(onClick = { onDelete(); removing = false }) { Text("移除") } },
        dismissButton = { TextButton(onClick = { removing = false }) { Text("取消") } })
    Column(
        modifier = modifier
            .testTag("library-grid-card-${work.id}")
            .combinedClickable(enabled = !busy, onClick = { if (available) onOpen(false) else menu = true },
                onLongClick = { menu = true }, onLongClickLabel = "作品操作"),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(6.dp))
        ) {
            val cover = work.coverUrl?.takeIf(String::isNotBlank)
            if (cover == null) {
                Box(
                    modifier = Modifier.fillMaxSize()
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "暂无封面",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                AsyncImage(
                    model = cover,
                    contentDescription = "${work.title}封面",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            }

            if (work.hasUpdate) {
                Surface(
                    modifier = Modifier.align(Alignment.TopStart).padding(5.dp),
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    shape = RoundedCornerShape(4.dp)
                ) {
                    Text("更新", modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall)
                }
            }
            if (work.chapterCount > 0) {
                Surface(
                    modifier = Modifier.align(Alignment.TopEnd).padding(5.dp),
                    color = Color.Black.copy(alpha = 0.58f),
                    contentColor = Color.White,
                    shape = RoundedCornerShape(4.dp)
                ) {
                    Text("${work.chapterCount}", modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall)
                }
            }
            if (!available) {
                Surface(
                    modifier = Modifier.align(Alignment.Center).padding(6.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    shape = RoundedCornerShape(4.dp)
                ) {
                    Text("来源失效", modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall)
                }
            }

            Box(modifier = Modifier.align(Alignment.TopEnd).padding(top = 32.dp, end = 2.dp)) {
                IconButton(
                    onClick = { menu = true },
                    enabled = !busy,
                    modifier = Modifier.background(Color.Black.copy(alpha = 0.34f), RoundedCornerShape(50))
                        .testTag("library-grid-menu-${work.id}")
                ) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "作品操作", tint = Color.White)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("续读") }, enabled = available && !busy && work.lastChapterUrl.isNotBlank(),
                        onClick = { menu = false; onOpen(true) })
                    DropdownMenuItem(text = { Text("目录") }, enabled = available && !busy,
                        onClick = { menu = false; onOpen(false) })
                    DropdownMenuItem(text = { Text(if (work.favorite) "取消收藏" else "收藏") }, enabled = !busy,
                        onClick = { menu = false; onFavorite() })
                    DropdownMenuItem(text = { Text("分类") }, enabled = !busy,
                        onClick = { menu = false; editing = true })
                    DropdownMenuItem(text = { Text("检查目录") }, enabled = available && !busy,
                        onClick = { menu = false; onCheck() })
                    if (work.hasUpdate) DropdownMenuItem(text = { Text("标记已查看") }, enabled = !busy,
                        onClick = { menu = false; onAcknowledge() })
                    DropdownMenuItem(text = { Text("移除") }, enabled = !busy,
                        onClick = { menu = false; removing = true })
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.86f)
                        )
                    )
                    .padding(start = 8.dp, end = 5.dp, top = 24.dp, bottom = 7.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            work.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = Color.White,
                            maxLines = 2,
                            minLines = 2,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                        Text(
                            work.lastChapterTitle.takeIf(String::isNotBlank)?.let { title ->
                                title + if (work.pageCount > 0) " · ${(work.page + 1).coerceIn(1, work.pageCount)}/${work.pageCount}" else ""
                            } ?: if (work.family == "MANGA") "漫画" else "小说",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.86f),
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                    }
                    if (available && !busy && work.lastChapterUrl.isNotBlank()) {
                        IconButton(
                            onClick = { onOpen(true) },
                            modifier = Modifier.size(34.dp)
                                .background(Color.Black.copy(alpha = 0.32f), RoundedCornerShape(50))
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = "续读", tint = Color.White)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LibraryWorkCard(work: LibraryWork, available: Boolean, busy: Boolean,
                    onOpen: (Boolean) -> Unit, onFavorite: () -> Unit,
                    onCheck: () -> Unit, onCategory: (String) -> Unit, onDelete: () -> Unit) {
    var editing by remember(work.id) { mutableStateOf(false) }
    var removing by remember(work.id) { mutableStateOf(false) }
    var category by remember(work.id, work.category) { mutableStateOf(work.category) }
    if (editing) AlertDialog(onDismissRequest = { editing = false }, title = { Text("作品分类") },
        text = { TextField(value = category, onValueChange = { category = it.take(40) }, singleLine = true) },
        confirmButton = { TextButton(onClick = { onCategory(category.trim()); editing = false }) { Text("保存") } },
        dismissButton = { TextButton(onClick = { editing = false }) { Text("取消") } })
    if (removing) AlertDialog(onDismissRequest = { removing = false }, title = { Text("移除书架记录？") },
        text = { Text("移除此作品的收藏及书架续读记录，不删除来源或漫画缓存。") },
        confirmButton = { TextButton(onClick = { onDelete(); removing = false }) { Text("移除") } },
        dismissButton = { TextButton(onClick = { removing = false }) { Text("取消") } })
    val cover = work.coverUrl?.takeIf(String::isNotBlank)
    Card(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (cover == null) {
                Box(
                    modifier = Modifier.width(76.dp).height(112.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    Text("无封面", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                AsyncImage(
                    model = cover,
                    contentDescription = "${work.title}封面",
                    modifier = Modifier.width(76.dp).height(112.dp),
                    contentScale = ContentScale.Crop
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(work.title, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                Text((if (work.family == "MANGA") "漫画" else "小说") + " · " + work.sourceName +
                    " · " + work.category.ifBlank { "未分类" }, style = MaterialTheme.typography.bodySmall)
                if (work.family == "MANGA") {
                    listOfNotNull(work.author, work.artist).filter(String::isNotBlank)
                        .joinToString(" · ").takeIf(String::isNotBlank)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    if (work.genresText.isNotBlank() || !work.publicationStatus.isNullOrBlank()) {
                        Text(listOfNotNull(work.publicationStatus, work.genresText.takeIf(String::isNotBlank))
                            .joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (work.lastChapterTitle.isNotBlank()) {
                    Text("上次：" + work.lastChapterTitle +
                        if (work.pageCount > 0) " · ${work.page + 1}/${work.pageCount} 页" else "")
                }
                if (work.hasUpdate) Text("目录发生变化", color = MaterialTheme.colorScheme.primary)
                if (work.lastCheckedAt > 0) Text("最近检查：${work.chapterCount} 章 · " +
                    java.text.DateFormat.getDateTimeInstance().format(java.util.Date(work.lastCheckedAt)), style = MaterialTheme.typography.bodySmall)
                if (!available) Text("原来源未加载或已失效；保留记录，不自动换源", color = MaterialTheme.colorScheme.error)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { onOpen(true) }, enabled = available && !busy && work.lastChapterUrl.isNotBlank()) { Text("续读") }
                    TextButton(onClick = { onOpen(false) }, enabled = available && !busy) { Text("目录") }
                    TextButton(onClick = onFavorite, enabled = !busy) { Text(if (work.favorite) "取消收藏" else "收藏") }
                }
                Row {
                    TextButton(onClick = onCheck, enabled = available && !busy) { Text("检查目录") }
                    TextButton(onClick = { editing = true }, enabled = !busy) { Text("分类") }
                    TextButton(onClick = { removing = true }, enabled = !busy) { Text("移除") }
                }
            }
        }
    }
}
