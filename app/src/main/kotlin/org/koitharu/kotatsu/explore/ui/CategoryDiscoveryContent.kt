package org.koitharu.kotatsu.explore.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.koitharu.kotatsu.R
import org.koitharu.kotatsu.core.model.getTitle
import org.koitharu.kotatsu.explore.domain.CategoryDiscoveryRepository
import org.koitharu.kotatsu.explore.domain.DiscoveryCategory
import org.koitharu.kotatsu.explore.domain.DiscoveryGenre
import org.koitharu.kotatsu.parsers.model.Manga
import org.koitharu.kotatsu.parsers.model.MangaSource

@Composable
internal fun CategoryDiscoveryContent(
    repository: CategoryDiscoveryRepository,
    initialNovel: Boolean,
    onDismiss: () -> Unit,
    onBook: (Manga) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var novel by remember { mutableStateOf(initialNovel) }
    var category by remember { mutableStateOf(DiscoveryCategory.POPULAR) }
    var genre by remember { mutableStateOf<DiscoveryGenre?>(null) }
    var genreExpanded by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(emptySet<MangaSource>()) }
    var busy by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<List<CategoryDiscoveryRepository.Section>?>(null) }
    val sources = remember(novel) { repository.availableSources(novel) }
    fun categoryLabel(value: DiscoveryCategory) = when(value) {
        DiscoveryCategory.POPULAR -> R.string.rc32_category_popular
        DiscoveryCategory.LATEST -> R.string.rc32_category_latest
        DiscoveryCategory.TOP_RATED -> R.string.rc32_category_rating
    }
    val genreLabels = listOf(R.string.rc32_genre_romance, R.string.rc32_genre_school,
        R.string.rc32_genre_fantasy, R.string.rc32_genre_adventure, R.string.rc32_genre_daily,
        R.string.rc32_genre_mystery, R.string.rc32_genre_scifi, R.string.rc32_genre_comedy,
        R.string.rc32_genre_action, R.string.rc32_genre_horror)
    Surface(shape = MaterialTheme.shapes.extraLarge) {
        Column(Modifier.padding(16.dp).heightIn(max = 600.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.rc32_discovery_title), style = MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = novel, enabled = !busy, onClick = {
                    novel = true; selected = emptySet(); report = null
                }, label = { Text(stringResource(R.string.rc32_updates_novels)) })
                FilterChip(selected = !novel, enabled = !busy, onClick = {
                    novel = false; selected = emptySet(); report = null
                }, label = { Text(stringResource(R.string.rc32_updates_manga)) })
            }
            DiscoveryCategory.entries.forEach { value ->
                FilterChip(selected = category == value, enabled = !busy,
                    onClick = { category = value; report = null },
                    label = { Text(stringResource(categoryLabel(value))) })
            }
            Box {
                TextButton(enabled = !busy, onClick = { genreExpanded = true }) {
                    Text(stringResource(genre?.let { genreLabels[it.ordinal] } ?: R.string.rc32_genre_all))
                }
                DropdownMenu(expanded = genreExpanded, onDismissRequest = { genreExpanded = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.rc32_genre_all)) },
                        onClick = { genre = null; genreExpanded = false; report = null })
                    DiscoveryGenre.entries.forEach { value ->
                        DropdownMenuItem(text = { Text(stringResource(genreLabels[value.ordinal])) },
                            onClick = { genre = value; genreExpanded = false; report = null })
                    }
                }
            }
            Text(stringResource(R.string.rc32_discovery_sources, selected.size, CategoryDiscoveryRepository.MAX_SOURCES))
            sources.forEach { source ->
                Row {
                    Checkbox(checked = source in selected,
                        enabled = !busy && (source in selected || selected.size < CategoryDiscoveryRepository.MAX_SOURCES),
                        onCheckedChange = { checked ->
                            selected = if (checked) selected + source else selected - source
                            report = null
                        })
                    Text(source.getTitle(context), modifier = Modifier.padding(top = 12.dp))
                }
            }
            Button(enabled = !busy && selected.isNotEmpty(), onClick = {
                val requested = selected.toSet()
                busy = true; report = null
                scope.launch {
                    try { report = repository.discover(category, novel, requested, genre) }
                    finally { busy = false }
                }
            }) { Text(stringResource(R.string.rc32_discovery_run)) }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            report?.let { sections ->
                Text(stringResource(R.string.rc32_discovery_notice), style = MaterialTheme.typography.bodySmall)
                if (sections.isEmpty()) Text(stringResource(R.string.rc32_discovery_empty))
                sections.forEach { section ->
                    HorizontalDivider()
                    Text(section.source.getTitle(context), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(when(section.status) {
                        CategoryDiscoveryRepository.Status.RESULTS -> R.string.rc32_discovery_results
                        CategoryDiscoveryRepository.Status.EMPTY -> R.string.rc32_discovery_empty
                        CategoryDiscoveryRepository.Status.UNSUPPORTED -> R.string.rc32_discovery_unsupported
                        CategoryDiscoveryRepository.Status.FAILED -> R.string.rc32_discovery_failed
                        CategoryDiscoveryRepository.Status.TIMEOUT -> R.string.rc32_discovery_timeout
                    }))
                    section.books.forEach { book ->
                        TextButton(onClick = { onBook(book) }) { Text(book.title) }
                    }
                }
            }
            TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        }
    }
}
