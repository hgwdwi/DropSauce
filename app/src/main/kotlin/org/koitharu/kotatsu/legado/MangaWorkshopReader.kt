package org.koitharu.kotatsu.legado

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.koitharu.kotatsu.R
import org.koitharu.kotatsu.comic.source.ComicPage
import org.koitharu.kotatsu.comic.source.ComicPageContentLoader
import org.koitharu.kotatsu.comic.source.cache.ComicPageCacheKey
import org.koitharu.kotatsu.comic.source.cache.ComicPageDiskCache
import kotlin.coroutines.coroutineContext

/** Consent to the exact chapter image list precedes entry; validated encoded pages use the bounded shared disk LRU. */
@Composable
internal fun MangaWorkshopReader(
    chapter: MangaWorkshopOnline.Chapter,
    comicPages: List<ComicPage>,
    pageContentLoader: ComicPageContentLoader,
    diskCache: ComicPageDiskCache,
    initialIndex: Int,
    registry: MangaWorkshopRegistry,
    entry: MangaWorkshopRegistry.Entry,
    savedBook: MangaWorkshopRegistry.Book?,
    onClose: (Int) -> Unit,
) {
    require(comicPages.size == chapter.pages.size) { "Comic page metadata is out of sync" }
    val cacheScope = remember(entry) { "${entry.id}\n${entry.raw}\n${entry.cdn}" }
    val cache = remember(chapter, cacheScope) {
        MangaReaderCache<MangaWorkshopOnline.ImagePreview>(24L * 1024 * 1024, 3) {
            it.bitmap.allocationByteCount.toLong()
        }
    }
    // Same-page misses share a keyed gate; different pages can decode at most two images at once.
    val requestGate = remember(chapter, cacheScope) { IllustrationLoadGate<String>(parallelism = 2) }
    var index by remember(chapter) { mutableIntStateOf(initialIndex.coerceIn(chapter.pages.indices)) }
    var retry by remember { mutableIntStateOf(0) }
    var loaded by remember { mutableStateOf<Pair<Int, MangaWorkshopOnline.ImagePreview>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var autoSave by remember { mutableStateOf(false) }
    var prefetch by remember(chapter) { mutableStateOf(false) }
    var prefetchPrevious by remember(chapter) { mutableStateOf(false) }
    var prefetchDepth by remember(chapter) { mutableIntStateOf(1) }
    var saving by remember { mutableStateOf(false) }
    var progressStatus by remember { mutableStateOf<Int?>(null) }
    var progress by remember { mutableStateOf(savedBook) }

    suspend fun load(page: Int): MangaWorkshopOnline.ImagePreview {
        val comicPage = comicPages.getOrNull(page) ?: error("Comic page is no longer available")
        val requestKey = ComicPageCacheKey.create(comicPage, cacheScope)

        // Keep both cache lookups inside the per-page gate. A waiter rechecks memory/disk state
        // after the active miss completes instead of issuing the same network request again.
        return requestGate.withKey(requestKey) {
            withContext(Dispatchers.IO) { registry.requireEnabled(entry) }
            cache.get(page)?.let { return@withKey it }

            var image: MangaWorkshopOnline.ImagePreview? = null
            try {
                val cached = diskCache.get(comicPage, cacheScope)
                if (cached != null) {
                    image = withContext(Dispatchers.Default) {
                        requestGate.withDecodePermit {
                            MangaWorkshopOnline.decodeImage(cached.bytes, cached.mime, maxSide = 2048)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Invalid or unreadable disk entries are treated as misses and replaced after a fetch.
            }

            if (image == null) {
                val content = requireNotNull(pageContentLoader.load(comicPage)) {
                    "Comic source did not provide page content"
                }
                val asset = MangaWorkshopOnline.readImageAsset(content)
                val decoded = withContext(Dispatchers.Default) {
                    requestGate.withDecodePermit {
                        MangaWorkshopOnline.decodeImage(asset, maxSide = 2048)
                    }
                }
                coroutineContext.ensureActive()
                withContext(Dispatchers.IO) { registry.requireEnabled(entry) }
                try {
                    diskCache.put(comicPage, cacheScope, asset.mime, asset.bytes)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // A full or unavailable cache must not prevent the current page from displaying.
                }
                image = decoded
            }

            coroutineContext.ensureActive()
            withContext(Dispatchers.IO) { registry.requireEnabled(entry) }
            val result = requireNotNull(image)
            cache.put(page, result)
            result
        }
    }

    LaunchedEffect(chapter, index, retry) {
        loaded = null
        failed = false
        progressStatus = null
        val selected = index
        try {
            val image = load(selected)
            coroutineContext.ensureActive()
            loaded = selected to image
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
    }

    // Keep navigation disabled while committing a checkpoint: avoid out-of-order page writes.
    LaunchedEffect(loaded, autoSave) {
        val page = loaded?.first ?: return@LaunchedEffect
        val book = progress ?: return@LaunchedEffect
        if (!autoSave || page != index) return@LaunchedEffect
        saving = true
        try {
            progress = withContext(Dispatchers.IO) { registry.checkpoint(entry, book, chapter, page) }
            progressStatus = R.string.rc41e5_saved
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { progressStatus = R.string.rc41e5_save_error }
        finally { saving = false }
    }

    // One prefetch coroutine loads nearest pages first and awaits each request before starting
    // the next. This caps prefetch network concurrency at one and is cancelled on navigation.
    LaunchedEffect(chapter, index, loaded, prefetch, prefetchPrevious, prefetchDepth) {
        if (loaded?.first != index) return@LaunchedEffect
        val targets = ComicPrefetchPlan.indices(
            currentIndex = index,
            pageCount = chapter.pages.size,
            previousDepth = if (prefetchPrevious) prefetchDepth else 0,
            nextDepth = if (prefetch) prefetchDepth else 0,
        )
        ComicPrefetchPlan.runSequentially(targets) { target ->
            coroutineContext.ensureActive()
            try { load(target) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                // A failed prefetch never changes displayed-page state; later targets may still load.
            }
        }
    }

    DisposableEffect(cache) {
        onDispose { cache.clear() }
    }

    Dialog(onDismissRequest = { if (!saving) onClose(index) },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.rc41e2_page, index + 1, chapter.pages.size))
                    TextButton(enabled = !saving, onClick = { onClose(index) }) {
                        Text(stringResource(R.string.rc41e5_close))
                    }
                }
                Box(modifier = Modifier.weight(1f).fillMaxWidth().background(Color.Black),
                    contentAlignment = Alignment.Center) {
                    val current = loaded?.takeIf { it.first == index }?.second
                    when {
                        current != null -> Image(bitmap = current.bitmap.asImageBitmap(),
                            contentDescription = stringResource(R.string.rc41e2_page, index + 1, chapter.pages.size),
                            modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                        failed -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(stringResource(R.string.rc41e2_error), color = Color.White,
                                modifier = Modifier.padding(16.dp))
                            Button(onClick = { retry++ }) { Text(stringResource(R.string.rc41e5_retry)) }
                        }
                        else -> CircularProgressIndicator()
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = prefetch, onCheckedChange = { prefetch = it }, enabled = !saving)
                    Text(stringResource(R.string.rc43c_prefetch_next), style = MaterialTheme.typography.bodySmall)
                }
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = prefetchPrevious, onCheckedChange = { prefetchPrevious = it }, enabled = !saving)
                    Text(stringResource(R.string.rc43c_prefetch_previous), style = MaterialTheme.typography.bodySmall)
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.rc43c_prefetch_depth, prefetchDepth),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    for (depth in 1..ComicPrefetchPlan.MAX_DEPTH) {
                        TextButton(
                            enabled = !saving,
                            onClick = { prefetchDepth = depth },
                        ) {
                            Text(if (prefetchDepth == depth) "[$depth]" else depth.toString())
                        }
                    }
                }
                Text(
                    stringResource(R.string.rc43c_prefetch_serial),
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
                if (savedBook != null) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = autoSave, onCheckedChange = { autoSave = it }, enabled = !saving)
                    Text(stringResource(R.string.rc41e5_autosave), style = MaterialTheme.typography.bodySmall)
                }
                progressStatus?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 12.dp)) }
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(enabled = !saving && index > 0, onClick = { index-- }) {
                        Text(stringResource(R.string.rc41b_previous))
                    }
                    TextButton(enabled = !saving && index + 1 < chapter.pages.size, onClick = { index++ }) {
                        Text(stringResource(R.string.rc38d_next))
                    }
                }
            }
        }
    }
}
