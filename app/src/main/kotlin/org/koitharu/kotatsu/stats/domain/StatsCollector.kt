package org.koitharu.kotatsu.stats.domain

import androidx.collection.LongSparseArray
import androidx.collection.set
import dagger.hilt.android.ViewModelLifecycle
import dagger.hilt.android.scopes.ViewModelScoped
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.koitharu.kotatsu.core.db.MangaDatabase
import org.koitharu.kotatsu.core.prefs.AppSettings
import org.koitharu.kotatsu.core.util.RetainedLifecycleCoroutineScope
import org.koitharu.kotatsu.core.util.ext.printStackTraceDebug
import org.koitharu.kotatsu.parsers.util.runCatchingCancellable
import org.koitharu.kotatsu.reader.ui.ReaderState
import org.koitharu.kotatsu.stats.data.StatsEntity
import org.koitharu.kotatsu.stats.data.NativeStatsWriteGate
import javax.inject.Inject

@ViewModelScoped
class StatsCollector @Inject constructor(
	private val db: MangaDatabase,
	private val settings: AppSettings,
	lifecycle: ViewModelLifecycle,
) {

	private val viewModelScope = RetainedLifecycleCoroutineScope(lifecycle)
	private val stats = LongSparseArray<Entry>(1)
	private var pendingWrite: Job? = null

	@Synchronized
	fun onStateChanged(mangaId: Long, state: ReaderState, totalPages: Int) {
		if (!settings.isStatsEnabled || settings.isIncognitoModeEnabled) {
			stats.remove(mangaId)
			return
		}
		val now = System.currentTimeMillis()
		val token = NativeStatsWriteGate.token()
		val entry = stats[mangaId]?.takeIf { it.generation == token }
		val pagesCount = totalPages.coerceAtLeast(0)
		if (entry == null) {
			stats[mangaId] = Entry(
				generation = token,
				state = state,
				totalPages = pagesCount,
				stats = StatsEntity(
					mangaId = mangaId,
					startedAt = now,
					duration = 0,
					pages = 0,
				),
			)
			return
		}
		val pagesDelta = if (entry.state.page != state.page || entry.state.chapterId != state.chapterId) 1 else 0
		val chaptersDelta = entry.getChaptersDelta(state, pagesCount)
		val newEntry = entry.copy(
			state = state,
			totalPages = pagesCount,
			stats = StatsEntity(
				mangaId = mangaId,
				startedAt = entry.stats.startedAt,
				duration = (now - entry.stats.startedAt).coerceAtLeast(0L),
				pages = entry.stats.pages + pagesDelta,
				chapters = entry.stats.chapters + chaptersDelta,
			),
		)
		stats[mangaId] = newEntry
		commit(newEntry.stats, newEntry.generation)
	}

	@Synchronized
	fun onPause(mangaId: Long) {
		val entry = stats[mangaId]
		if (entry != null && settings.isStatsEnabled && !settings.isIncognitoModeEnabled) {
			commit(
				entry.stats.copy(
					duration = (System.currentTimeMillis() - entry.stats.startedAt).coerceAtLeast(0L),
				), entry.generation,
			)
		}
		stats.remove(mangaId)
	}

	@Synchronized
	fun discard(mangaId: Long) {
		stats.remove(mangaId)
	}

	private fun commit(entity: StatsEntity, generation: Long) {
		val previous = pendingWrite
		pendingWrite = viewModelScope.launch(Dispatchers.Default) {
			previous?.join()
			runCatchingCancellable {
				NativeStatsWriteGate.write(generation) {
					if (settings.isStatsEnabled && !settings.isIncognitoModeEnabled) db.getStatsDao().upsert(entity)
				}
			}.onFailure { e ->
				e.printStackTraceDebug()
			}
		}
	}

	private data class Entry(
		val generation: Long,
		val state: ReaderState,
		val totalPages: Int,
		val stats: StatsEntity,
		val countedChapters: MutableSet<Long> = HashSet(),
	) {

		fun getChaptersDelta(newState: ReaderState, newTotalPages: Int): Int {
			var result = 0
			if (state.chapterId != newState.chapterId && isChapterCompleted(state, totalPages)) {
				result += countChapter(state.chapterId)
			}
			if (
				state.chapterId == newState.chapterId &&
				!isChapterCompleted(state, totalPages) &&
				isChapterCompleted(newState, newTotalPages)
			) {
				result += countChapter(newState.chapterId)
			}
			return result
		}

		private fun countChapter(chapterId: Long): Int {
			return if (countedChapters.add(chapterId)) 1 else 0
		}
	}

	private companion object {

		fun isChapterCompleted(state: ReaderState, totalPages: Int): Boolean {
			return totalPages > 0 && state.page >= totalPages - 1
		}
	}
}
