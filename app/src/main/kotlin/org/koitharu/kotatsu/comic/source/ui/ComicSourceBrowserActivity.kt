package org.koitharu.kotatsu.comic.source.ui

import android.view.View
import androidx.activity.compose.BackHandler
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowInsetsCompat
import androidx.viewbinding.ViewBinding
import coil3.ImageLoader
import coil3.compose.AsyncImage
import dagger.hilt.android.AndroidEntryPoint
import org.koitharu.kotatsu.R
import org.koitharu.kotatsu.comic.source.ComicChapter
import org.koitharu.kotatsu.comic.source.ComicPage
import org.koitharu.kotatsu.comic.source.ComicSourceDescriptor
import org.koitharu.kotatsu.comic.source.ComicSourceFailure
import org.koitharu.kotatsu.comic.source.ComicSourceKind
import org.koitharu.kotatsu.comic.source.ComicSourceSearchSection
import org.koitharu.kotatsu.comic.source.ComicWork
import org.koitharu.kotatsu.core.ui.BaseActivity
import org.koitharu.kotatsu.settings.compose.DropSauceTheme
import javax.inject.Inject

@AndroidEntryPoint
class ComicSourceBrowserActivity : BaseActivity<ViewBinding>() {

    private val viewModel by viewModels<ComicSourceBrowserViewModel>()

    @Inject
    lateinit var imageLoader: ImageLoader

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        val composeView = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        }
        setContentView(object : ViewBinding {
            override fun getRoot(): View = composeView
        })
        composeView.setContent {
            val state by viewModel.state.collectAsState()
            val loading by viewModel.isLoading.collectAsState()
            DropSauceTheme {
                ComicSourceBrowserScreen(
                    state = state,
                    isLoading = loading,
                    imageLoader = imageLoader,
                    onFinish = ::finish,
                    onNavigateBack = viewModel::back,
                    onQueryChanged = viewModel::setQuery,
                    onToggleSource = viewModel::toggleSource,
                    onRefresh = viewModel::refreshSources,
                    onSearch = viewModel::search,
                    onOpenWork = viewModel::openWork,
                    onOpenChapter = viewModel::openChapter,
                    onLoadPage = viewModel::loadPage,
                )
            }
        }
    }

    override fun onApplyWindowInsets(v: View, insets: WindowInsetsCompat): WindowInsetsCompat = insets
}

@Composable
private fun ComicSourceBrowserScreen(
    state: ComicSourceBrowserState,
    isLoading: Boolean,
    imageLoader: ImageLoader,
    onFinish: () -> Unit,
    onNavigateBack: () -> Unit,
    onQueryChanged: (String) -> Unit,
    onToggleSource: (String) -> Unit,
    onRefresh: () -> Unit,
    onSearch: () -> Unit,
    onOpenWork: (ComicWork) -> Unit,
    onOpenChapter: (ComicChapter) -> Unit,
    onLoadPage: (Int) -> Unit,
) {
    BackHandler(
        enabled = state.screen != ComicBrowserScreen.SEARCH,
        onBack = onNavigateBack,
    )
    when (state.screen) {
        ComicBrowserScreen.SEARCH -> ComicSourceSearchContent(
            state = state,
            isLoading = isLoading,
            onBack = onFinish,
            onQueryChanged = onQueryChanged,
            onToggleSource = onToggleSource,
            onRefresh = onRefresh,
            onSearch = onSearch,
            onOpenWork = onOpenWork,
        )
        ComicBrowserScreen.DETAILS -> ComicSourceDetailsContent(
            state = state,
            isLoading = isLoading,
            onBack = onNavigateBack,
            onOpenChapter = onOpenChapter,
        )
        ComicBrowserScreen.READER -> ComicSourceReaderContent(
            state = state,
            isLoading = isLoading,
            imageLoader = imageLoader,
            onBack = onNavigateBack,
            onLoadPage = onLoadPage,
        )
    }
}

@Composable
private fun ComicSourceSearchContent(
    state: ComicSourceBrowserState,
    isLoading: Boolean,
    onBack: () -> Unit,
    onQueryChanged: (String) -> Unit,
    onToggleSource: (String) -> Unit,
    onRefresh: () -> Unit,
    onSearch: () -> Unit,
    onOpenWork: (ComicWork) -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onBack) {
                    Text(stringResource(R.string.back))
                }
                Text(
                    text = stringResource(R.string.comic_source_search),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onRefresh, enabled = !isLoading) {
                    Text(stringResource(R.string.comic_source_refresh))
                }
            }

            OutlinedTextField(
                value = state.query,
                onValueChange = onQueryChanged,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.comic_source_search_hint)) },
                singleLine = true,
                enabled = !isLoading,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            )

            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(
                        R.string.comic_source_select_count,
                        state.selectedSourceIds.size,
                        MAX_SELECTED_SOURCES,
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = stringResource(R.string.comic_source_select_limit),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))

            if (state.sources.isEmpty() && isLoading) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    CircularProgressIndicator()
                }
            } else if (state.sources.isEmpty()) {
                Text(
                    text = stringResource(R.string.comic_source_none_available),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.sources, key = { it.id }) { source ->
                        val selected = source.id in state.selectedSourceIds
                        FilterChip(
                            selected = selected,
                            enabled = !isLoading && source.enabled &&
                                (selected || state.selectedSourceIds.size < MAX_SELECTED_SOURCES),
                            onClick = { onToggleSource(source.id) },
                            label = {
                                Column {
                                    Text(source.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = sourceKindLabel(source),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            },
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Button(
                onClick = onSearch,
                enabled = !isLoading && state.query.isNotBlank() && state.selectedSourceIds.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(stringResource(R.string.comic_source_search_button))
            }

            state.errorMessage?.let {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            Spacer(Modifier.height(12.dp))
            if (state.hasSearched && state.results.isEmpty() && !isLoading) {
                Text(
                    text = stringResource(R.string.comic_source_no_results),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(state.results, key = { it.source.id }) { section ->
                    ComicSourceResultCard(section = section, onOpenWork = onOpenWork)
                }
            }
        }
    }
}

@Composable
private fun ComicSourceResultCard(
    section: ComicSourceSearchSection,
    onOpenWork: (ComicWork) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(section.source.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = sourceKindLabel(section.source),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = section.totalCount.toString(),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            when (section.failure) {
                ComicSourceFailure.DISABLED -> Text(
                    stringResource(R.string.comic_source_disabled),
                    color = MaterialTheme.colorScheme.error,
                )
                ComicSourceFailure.REQUEST_FAILED -> Text(
                    stringResource(R.string.comic_source_request_failed),
                    color = MaterialTheme.colorScheme.error,
                )
                null -> if (section.works.isEmpty()) {
                    Text(
                        stringResource(R.string.comic_source_no_results),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            section.works.forEach { work ->
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenWork(work) }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(work.title, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = work.url,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(R.string.comic_source_open_details),
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
    }
}

@Composable
private fun ComicSourceDetailsContent(
    state: ComicSourceBrowserState,
    isLoading: Boolean,
    onBack: () -> Unit,
    onOpenChapter: (ComicChapter) -> Unit,
) {
    val work = state.selectedWork
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .padding(horizontal = 16.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onBack) { Text(stringResource(R.string.back)) }
                Text(
                    text = stringResource(R.string.comic_source_details),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
            }
            if (work != null) {
                Text(work.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    text = state.sources.firstOrNull { it.id == work.sourceId }?.name ?: work.sourceId,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = work.url,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(12.dp))
            if (isLoading && state.chapters.isEmpty()) {
                CircularProgressIndicator()
            }
            state.errorMessage?.let {
                Text(it, color = MaterialTheme.colorScheme.error)
            }
            if (!isLoading && state.chapters.isEmpty() && state.errorMessage == null) {
                Text(
                    stringResource(R.string.comic_source_no_chapters),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(state.chapters, key = { it.sourceId + it.url }) { chapter ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenChapter(chapter) },
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(chapter.title, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    text = stringResource(R.string.comic_source_chapter_number, chapter.ordinal + 1),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                stringResource(R.string.comic_source_read),
                                color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ComicSourceReaderContent(
    state: ComicSourceBrowserState,
    isLoading: Boolean,
    imageLoader: ImageLoader,
    onBack: () -> Unit,
    onLoadPage: (Int) -> Unit,
) {
    val chapter = state.selectedChapter
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onBack) { Text(stringResource(R.string.back)) }
                Text(
                    text = chapter?.title.orEmpty(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = stringResource(R.string.comic_source_page_count, state.pages.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (isLoading && state.pages.isEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    CircularProgressIndicator()
                }
            } else if (!isLoading && state.pages.isEmpty() && state.errorMessage == null) {
                Text(
                    stringResource(R.string.comic_source_no_pages),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            state.errorMessage?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(state.pages, key = { it.index }) { page ->
                    val bytes = state.pageImages[page.index]
                    val loadingPage = page.index in state.loadingPageIndices
                    val pageError = state.pageErrors[page.index]
                    LaunchedEffect(chapter?.url, page.index, bytes != null, loadingPage, pageError) {
                        if (bytes == null && !loadingPage && pageError == null) {
                            onLoadPage(page.index)
                        }
                    }
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        when {
                            bytes != null -> AsyncImage(
                                model = bytes,
                                imageLoader = imageLoader,
                                contentDescription = stringResource(R.string.comic_source_page_description, page.index + 1),
                                contentScale = ContentScale.FillWidth,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            loadingPage -> Row(
                                modifier = Modifier.fillMaxWidth().padding(24.dp),
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                CircularProgressIndicator()
                            }
                            pageError != null -> Column(Modifier.padding(16.dp)) {
                                Text(pageError, color = MaterialTheme.colorScheme.error)
                                TextButton(onClick = { onLoadPage(page.index) }) {
                                    Text(stringResource(R.string.comic_source_retry))
                                }
                            }
                            else -> Spacer(Modifier.height(24.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun sourceKindLabel(source: ComicSourceDescriptor): String = when (source.kind) {
    ComicSourceKind.MIHON_EXTENSION -> "Mihon"
    ComicSourceKind.KOTATSU_PARSER -> "Parser"
    ComicSourceKind.LEGADO_RULE -> "Legado"
    ComicSourceKind.CUSTOM_CSS -> "CSS"
}

private const val MAX_SELECTED_SOURCES = 4
