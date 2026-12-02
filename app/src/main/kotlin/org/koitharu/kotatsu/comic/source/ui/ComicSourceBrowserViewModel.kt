package org.koitharu.kotatsu.comic.source.ui

import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.koitharu.kotatsu.comic.source.ComicSourceDescriptor
import org.koitharu.kotatsu.comic.source.ComicSourceSearchSection
import org.koitharu.kotatsu.comic.source.ComicSourceSession
import org.koitharu.kotatsu.core.ui.BaseViewModel
import javax.inject.Inject

internal data class ComicSourceBrowserState(
    val query: String = "",
    val sources: List<ComicSourceDescriptor> = emptyList(),
    val selectedSourceIds: List<String> = emptyList(),
    val results: List<ComicSourceSearchSection> = emptyList(),
    val hasSearched: Boolean = false,
    val errorMessage: String? = null,
)

@HiltViewModel
internal class ComicSourceBrowserViewModel @Inject constructor(
    private val session: ComicSourceSession,
) : BaseViewModel() {

    private val mutableState = MutableStateFlow(ComicSourceBrowserState())
    val state = mutableState.asStateFlow()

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

    private companion object {
        const val MAX_QUERY_LENGTH = 256
        const val MAX_SELECTED_SOURCES = 4
    }
}
