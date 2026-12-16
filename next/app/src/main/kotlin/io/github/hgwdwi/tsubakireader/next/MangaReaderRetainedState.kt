package io.github.hgwdwi.tsubakireader.next

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.hgwdwi.tsubakireader.next.data.ReaderDatabase
import io.github.hgwdwi.tsubakireader.next.reader.MangaReaderProgressWriter
import io.github.hgwdwi.tsubakireader.next.data.LibraryWork
import io.github.hgwdwi.tsubakireader.next.reader.MangaReaderSession
import io.github.hgwdwi.tsubakireader.next.source.MangaChapter
import io.github.hgwdwi.tsubakireader.next.source.MangaDetail

/**
 * Retains the active manga reader across Activity configuration changes.
 *
 * MangaReaderSession contains a live source-engine graph and is intentionally not
 * serialized. The page index remains durable in MangaReaderStore; this ViewModel
 * keeps the active graph alive while Android recreates MainActivity for rotation
 * or window-size changes. Process-death restoration is a separate workflow.
 */
class MangaReaderRetainedState : ViewModel() {
    val mangaReaderSession: MutableState<MangaReaderSession?> = mutableStateOf(null)
    val mangaResumePage: MutableState<Int?> = mutableStateOf(null)
    val mangaWork: MutableState<LibraryWork?> = mutableStateOf(null)
    val selectedMangaSourceId: MutableState<String> = mutableStateOf("")
    val selectedMangaDetail: MutableState<MangaDetail?> = mutableStateOf(null)
    val mangaChapters: MutableState<List<MangaChapter>> = mutableStateOf(emptyList())
    val mangaReaderToken: MutableState<MangaReaderProgressWriter.ReaderToken?> = mutableStateOf(null)

    private var progressWriter: MangaReaderProgressWriter? = null

    fun progressWriter(database: ReaderDatabase): MangaReaderProgressWriter =
        progressWriter ?: MangaReaderProgressWriter(
            scope = viewModelScope,
            database = database,
        ).also { progressWriter = it }

    override fun onCleared() {
        mangaReaderToken.value = null
        progressWriter?.close()
        super.onCleared()
    }
}
