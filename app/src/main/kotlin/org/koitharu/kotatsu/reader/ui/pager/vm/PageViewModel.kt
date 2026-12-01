package org.koitharu.kotatsu.reader.ui.pager.vm

import android.content.Context
import android.graphics.Rect
import android.net.Uri
import androidx.annotation.WorkerThread
import com.davemorrissey.labs.subscaleview.DefaultOnImageEventListener
import com.davemorrissey.labs.subscaleview.ImageSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.withContext
import okio.IOException
import org.koitharu.kotatsu.R
import org.koitharu.kotatsu.core.exceptions.resolve.ExceptionResolver
import org.koitharu.kotatsu.core.os.NetworkState
import org.koitharu.kotatsu.core.util.ext.copyToClipboard
import org.koitharu.kotatsu.core.util.ext.isPdfUri
import org.koitharu.kotatsu.core.util.ext.printStackTraceDebug
import org.koitharu.kotatsu.core.util.ext.throttle
import org.koitharu.kotatsu.parsers.model.MangaPage
import org.koitharu.kotatsu.reader.domain.PageLoader
import org.koitharu.kotatsu.reader.ui.config.ReaderSettings

class PageViewModel(
	private val loader: PageLoader,
	val settingsProducer: ReaderSettings.Producer,
	private val networkState: NetworkState,
	private val exceptionResolver: ExceptionResolver,
	private val isWebtoon: Boolean,
) : DefaultOnImageEventListener {

	private val scope = loader.loaderScope + Dispatchers.Main.immediate
	private var job: Job? = null
	private var cachedBounds: Rect? = null
	private var shownPageId: Long? = null

	/** Size check for "rotate wide pages", done before the image is shown so it can be rotated up front. */
	var isWidePage = false
		private set

	/** Which half of a wide page to show, set by the holder before binding; null shows the whole page. */
	var splitSide: SplitSide? = null

	/** The page was wide and only [splitSide] of it is shown. */
	var isSplit = false
		private set

	val state = MutableStateFlow<PageState>(PageState.Empty)

	fun isLoading() = job?.isActive == true

	fun onBind(page: MangaPage) {
		if (page.id != shownPageId) {
			shownPageId?.let { loader.setPageShown(it, false) }
			loader.setPageShown(page.id, true)
			shownPageId = page.id
		}
		val prevJob = job
		job = scope.launch(Dispatchers.Default) {
			prevJob?.cancelAndJoin()
			doLoad(page, force = false, canRetryOnResumeOnFailure = true)
		}
	}

	fun retry(page: MangaPage, isFromUser: Boolean) {
		val prevJob = job
		job = scope.launch {
			prevJob?.cancelAndJoin()
			val e = (state.value as? PageState.Error)?.error
			if (e != null && ExceptionResolver.canResolve(e)) {
				if (isFromUser) {
					exceptionResolver.resolve(e)
				}
			}
			withContext(Dispatchers.Default) {
				doLoad(page, force = true, canRetryOnResumeOnFailure = false)
			}
		}
	}

	fun retryOnResume(page: MangaPage) {
		if (isLoading()) return
		val error = state.value as? PageState.Error ?: return
		if (error.canRetryOnResume) retry(page, isFromUser = false)
	}

	fun copyErrorToClipboard(context: Context) {
		val e = (state.value as? PageState.Error)?.error ?: return
		context.copyToClipboard(context.getString(R.string.error), e.stackTraceToString())
	}

	fun onRecycle() {
		state.value = PageState.Empty
		cachedBounds = null
		job?.cancel()
		shownPageId?.let { loader.setPageShown(it, false) }
		shownPageId = null
	}

	override fun onImageLoaded() {
		state.update { currentState ->
			if (currentState is PageState.Loaded) {
				PageState.Shown(currentState.source, currentState.isConverted)
			} else {
				currentState
			}
		}
	}

	override fun onImageLoadError(e: Throwable) {
		e.printStackTraceDebug()

		state.update { currentState ->
			if (currentState is PageState.Loaded) {
				val uri = (currentState.source as? ImageSource.Uri)?.uri
				if (!currentState.isConverted && uri != null && !uri.isPdfUri() && e is IOException) {
					tryConvert(uri, e)
					PageState.Converting()
				} else {
					PageState.Error(e, canRetryOnResume = false)
				}
			} else {
				currentState
			}
		}
	}

	private fun tryConvert(uri: Uri, e: Exception) {
		val prevJob = job
		job = scope.launch(Dispatchers.Default) {
			prevJob?.join()
			state.value = PageState.Converting()
			try {
				val newUri = loader.convertBimap(uri)
				state.value = PageState.Loaded(prepareSource(newUri), isConverted = true)
			} catch (ce: CancellationException) {
				throw ce
			} catch (e2: Throwable) {
				e2.printStackTrace()
				e.addSuppressed(e2)
				state.value = PageState.Error(e, canRetryOnResume = false)
			}
		}
	}

	@WorkerThread
	private suspend fun doLoad(
		data: MangaPage,
		force: Boolean,
		canRetryOnResumeOnFailure: Boolean,
	) {
		loadWithOneReconnect(
			initialForce = force,
			isOffline = { !networkState.value },
			awaitConnection = { networkState.awaitForConnection() },
			onFailure = { e ->
				e.printStackTraceDebug()
				state.value = PageState.Error(
					error = e,
					canRetryOnResume = canRetryOnResumeOnFailure &&
						PageRetryPolicy.canRetryOnResume(e, ExceptionResolver.canResolve(e)),
				)
			},
		) { forceLoad ->
			coroutineScope {
				state.value = PageState.Loading(-1)
				val task = loader.loadPageAsync(data, forceLoad)
				val progressObserver = observeProgress(this, task.progressAsFlow())
				val uri = task.awaitAndStopProgress(progressObserver)
				val source = prepareSource(uri)
				ensureActive()
				state.value = PageState.Loaded(source, isConverted = false)
			}
		}
	}

	private fun observeProgress(scope: CoroutineScope, progress: Flow<Float>) = progress
		.throttle(250)
		.onEach {
			val progressValue = (100 * it).toInt()
			state.update { currentState ->
				if (currentState is PageState.Loading) {
					currentState.copy(progress = progressValue)
				} else {
					currentState
				}
			}
		}.launchIn(scope)

	/**
	 * Crops, checks for a wide page and, when [splitSide] asks for it, picks that half of the page.
	 * Wideness is checked even while the wide-page options are off, so switching them on applies to loaded pages.
	 */
	private suspend fun prepareSource(uri: Uri): ImageSource {
		cachedBounds = if (settingsProducer.value.isPagesCropEnabled(isWebtoon)) {
			loader.getTrimmedBounds(uri)
		} else {
			null
		}
		val bounds = if (isWebtoon) null else cachedBounds ?: loader.getImageBounds(uri)
		isWidePage = bounds != null && bounds.width() > bounds.height()
		val side = splitSide
		isSplit = isWidePage && side != null
		val region = if (isSplit && bounds != null) {
			val middle = bounds.centerX()
			if (side == SplitSide.LEFT) {
				Rect(bounds.left, bounds.top, middle, bounds.bottom)
			} else {
				Rect(middle, bounds.top, bounds.right, bounds.bottom)
			}
		} else {
			cachedBounds
		}
		// a PDF page always goes through tiles: drawn whole at its full zoom size it would not fit in memory
		return uri.toImageSource(region ?: if (uri.isPdfUri()) bounds ?: loader.getImageBounds(uri) else null)
	}

	enum class SplitSide { LEFT, RIGHT }

	private fun Uri.toImageSource(bounds: Rect?): ImageSource {
		val source = ImageSource.uri(this)
		return if (bounds != null) {
			source.region(bounds)
		} else {
			source
		}
	}
}
