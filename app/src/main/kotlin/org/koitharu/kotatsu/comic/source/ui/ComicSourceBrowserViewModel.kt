package org.koitharu.kotatsu.comic.source.ui

import android.graphics.BitmapFactory
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.LinkedHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import org.koitharu.kotatsu.comic.source.ComicChapter
import org.koitharu.kotatsu.comic.source.ComicPage
import org.koitharu.kotatsu.comic.source.ComicPageContent
import org.koitharu.kotatsu.comic.source.ComicPageContentLoader
import org.koitharu.kotatsu.comic.source.ComicSourceDescriptor
import org.koitharu.kotatsu.comic.source.ComicSourceSearchSection
import org.koitharu.kotatsu.comic.source.ComicSourceSession
import org.koitharu.kotatsu.comic.source.ComicWork
import org.koitharu.kotatsu.core.ui.BaseViewModel
import javax.inject.Inject

internal enum class ComicBrowserScreen { SEARCH, DETAILS, READER }

internal data class ComicSourceBrowserState(
    val screen: ComicBrowserScreen = ComicBrowserScreen.SEARCH,
    val query: String = "",
    val sources: List<ComicSourceDescriptor> = emptyList(),
    val selectedSourceIds: List<String> = emptyList(),
    val results: List<ComicSourceSearchSection> = emptyList(),
    val selectedWork: ComicWork? = null,
    val chapters: List<ComicChapter> = emptyList(),
    val selectedChapter: ComicChapter? = null,
    val pages: List<ComicPage> = emptyList(),
    val pageImages: Map<Int, ByteArray> = emptyMap(),
    val loadingPageIndices: Set<Int> = emptySet(),
    val pageErrors: Map<Int, String> = emptyMap(),
    val hasSearched: Boolean = false,
    val errorMessage: String? = null,
)

@HiltViewModel
internal class ComicSourceBrowserViewModel @Inject constructor(
    private val session: ComicSourceSession,
) : BaseViewModel() {

    private val mutableState = MutableStateFlow(ComicSourceBrowserState())
    val state = mutableState.asStateFlow()

    private val pageLoadSemaphore = Semaphore(2)

    private val fallbackClient = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .build()

    init {
        refreshSources()
    }

    fun setQuery(value: String) {
        mutableState.update {
            it.copy(query = value.take(MAX_QUERY_LENGTH), errorMessage = null)
        }
    }

    fun toggleSource(sourceId: String) {
        mutableState.update { current ->
            val source = current.sources.firstOrNull { it.id == sourceId } ?: return@update current
            if (!source.enabled) return@update current
            val selected = current.selectedSourceIds
            if (sourceId in selected) {
                current.copy(selectedSourceIds = selected - sourceId, errorMessage = null)
            } else if (selected.size < MAX_SELECTED_SOURCES) {
                current.copy(selectedSourceIds = selected + sourceId, errorMessage = null)
            } else {
                current.copy(errorMessage = "最多同时搜索 $MAX_SELECTED_SOURCES 个来源")
            }
        }
    }

    fun refreshSources() {
        launchLoadingJob(Dispatchers.IO) {
            try {
                val engine = session.refreshEngine()
                val sources = engine.sources()
                mutableState.update { current ->
                    val stillEnabled = current.selectedSourceIds.filter { id ->
                        sources.any { it.id == id && it.enabled }
                    }
                    val selected = stillEnabled.ifEmpty {
                        sources.asSequence().filter { it.enabled }
                            .take(MAX_SELECTED_SOURCES).map { it.id }.toList()
                    }
                    current.copy(
                        sources = sources,
                        selectedSourceIds = selected,
                        results = emptyList(),
                        hasSearched = false,
                        errorMessage = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutableState.update { it.copy(errorMessage = e.message ?: "无法加载漫画来源") }
            }
        }
    }

    fun search() {
        val snapshot = state.value
        val query = snapshot.query.trim()
        val selected = snapshot.selectedSourceIds
        if (query.isEmpty()) {
            mutableState.update { it.copy(errorMessage = "请输入作品名称") }
            return
        }
        if (selected.isEmpty()) {
            mutableState.update { it.copy(errorMessage = "请至少选择一个已启用的来源") }
            return
        }
        mutableState.update { it.copy(results = emptyList(), hasSearched = false, errorMessage = null) }
        launchLoadingJob(Dispatchers.IO) {
            try {
                val sections = session.currentEngine().search(query, selected)
                mutableState.update {
                    if (it.query.trim() != query || it.selectedSourceIds != selected) it
                    else it.copy(results = sections, hasSearched = true, errorMessage = null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutableState.update {
                    it.copy(hasSearched = true, results = emptyList(), errorMessage = e.message ?: "搜索失败")
                }
            }
        }
    }

    fun openWork(work: ComicWork) {
        mutableState.update {
            it.copy(
                screen = ComicBrowserScreen.DETAILS,
                selectedWork = work,
                chapters = emptyList(),
                selectedChapter = null,
                pages = emptyList(),
                pageImages = emptyMap(),
                loadingPageIndices = emptySet(),
                pageErrors = emptyMap(),
                errorMessage = null,
            )
        }
        launchLoadingJob(Dispatchers.IO) {
            try {
                val chapters = session.currentEngine().chapters(work)
                mutableState.update {
                    if (it.selectedWork != work) it
                    else it.copy(chapters = chapters, errorMessage = null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutableState.update {
                    if (it.selectedWork != work) it
                    else it.copy(errorMessage = e.message ?: "无法加载章节")
                }
            }
        }
    }

    fun openChapter(chapter: ComicChapter) {
        val work = state.value.selectedWork ?: return
        if (chapter.sourceId != work.sourceId || chapter.workUrl != work.url) return
        mutableState.update {
            it.copy(
                screen = ComicBrowserScreen.READER,
                selectedChapter = chapter,
                pages = emptyList(),
                pageImages = emptyMap(),
                loadingPageIndices = emptySet(),
                pageErrors = emptyMap(),
                errorMessage = null,
            )
        }
        launchLoadingJob(Dispatchers.IO) {
            try {
                val pages = session.currentEngine().pages(chapter)
                mutableState.update {
                    if (it.selectedChapter != chapter) it
                    else it.copy(pages = pages, errorMessage = null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutableState.update {
                    if (it.selectedChapter != chapter) it
                    else it.copy(errorMessage = e.message ?: "无法加载漫画页面")
                }
            }
        }
    }

    fun loadPage(index: Int) {
        val snapshot = state.value
        val chapter = snapshot.selectedChapter ?: return
        val page = snapshot.pages.getOrNull(index) ?: return
        if (index in snapshot.pageImages || index in snapshot.loadingPageIndices) return

        mutableState.update {
            it.copy(
                loadingPageIndices = it.loadingPageIndices + index,
                pageErrors = it.pageErrors - index,
            )
        }
        launchJob(Dispatchers.IO) {
            try {
                pageLoadSemaphore.acquire()
                try {
                    if (state.value.selectedChapter == chapter) {
                        val engine = session.currentEngine()
                        val content = ComicPageContentLoader(engine).load(page)
                            ?: ComicPageContent(url = page.url)
                        val bytes = readImageBytes(content)
                        validateImageDimensions(bytes)
                        mutableState.update { current ->
                            if (current.selectedChapter != chapter) current
                            else {
                                val cache = LinkedHashMap(current.pageImages)
                                cache[index] = bytes
                                while (cache.size > MAX_CACHED_PAGE_IMAGES) {
                                    cache.remove(cache.keys.first())
                                }
                                current.copy(
                                    pageImages = cache,
                                    loadingPageIndices = current.loadingPageIndices - index,
                                    pageErrors = current.pageErrors - index,
                                )
                            }
                        }
                    }
                } finally {
                    pageLoadSemaphore.release()
                }
            } catch (e: CancellationException) {
                mutableState.update { it.copy(loadingPageIndices = it.loadingPageIndices - index) }
                throw e
            } catch (e: Exception) {
                mutableState.update { current ->
                    if (current.selectedChapter != chapter) current
                    else current.copy(
                        loadingPageIndices = current.loadingPageIndices - index,
                        pageErrors = current.pageErrors + (index to (e.message ?: "页面加载失败")),
                    )
                }
            }
        }
    }

    fun back() {
        mutableState.update { current ->
            when (current.screen) {
                ComicBrowserScreen.SEARCH -> current
                ComicBrowserScreen.DETAILS -> current.copy(
                    screen = ComicBrowserScreen.SEARCH,
                    selectedWork = null,
                    chapters = emptyList(),
                    selectedChapter = null,
                    pages = emptyList(),
                    pageImages = emptyMap(),
                    loadingPageIndices = emptySet(),
                    pageErrors = emptyMap(),
                    errorMessage = null,
                )
                ComicBrowserScreen.READER -> current.copy(screen = ComicBrowserScreen.DETAILS)
            }
        }
    }

    private fun validateImageDimensions(bytes: ByteArray) {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        val width = options.outWidth
        val height = options.outHeight
        if (width <= 0 || height <= 0) throw IOException("Invalid image dimensions")
        if (width > MAX_IMAGE_DIMENSION || height > MAX_IMAGE_DIMENSION ||
            width.toLong() * height > MAX_IMAGE_PIXELS
        ) {
            throw IOException("Image dimensions exceed the reader limit")
        }
    }

    private fun readImageBytes(content: ComicPageContent): ByteArray {
        val response = content.response ?: run {
            val url = content.url.toHttpUrlOrNull()
                ?: throw IOException("Invalid image URL")
            if (url.username.isNotEmpty() || url.password.isNotEmpty()) {
                throw IOException("Image URL must not contain embedded credentials")
            }
            val request = Request.Builder()
                .url(url)
                .get()
                .apply { content.headers?.let { headers(it) } }
                .build()
            fallbackClient.newCall(request).execute()
        }
        return response.use { result ->
            if (!result.isSuccessful) throw IOException("Image request failed: HTTP ${result.code}")
            val body = result.body ?: throw IOException("Image response has no body")
            val contentType = body.contentType()
            if (contentType != null && contentType.type != "image" &&
                contentType.toString() != "application/octet-stream"
            ) {
                throw IOException("Source returned a non-image response")
            }
            val declaredLength = body.contentLength()
            if (declaredLength > MAX_PAGE_BYTES) throw IOException("Image exceeds the page size limit")
            val output = ByteArrayOutputStream(
                if (declaredLength > 0L && declaredLength <= MAX_PAGE_BYTES) declaredLength.toInt() else 8 * 1024,
            )
            body.byteStream().use { input ->
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > MAX_PAGE_BYTES) throw IOException("Image exceeds the page size limit")
                    output.write(buffer, 0, count)
                }
            }
            if (output.size() == 0) throw IOException("Image response is empty")
            output.toByteArray()
        }
    }

    private companion object {
        const val MAX_QUERY_LENGTH = 256
        const val MAX_SELECTED_SOURCES = 4
        const val MAX_PAGE_BYTES = 12 * 1024 * 1024
        const val MAX_CACHED_PAGE_IMAGES = 3
        const val MAX_IMAGE_DIMENSION = 30_000
        const val MAX_IMAGE_PIXELS = 40_000_000L
    }
}
