package org.koitharu.kotatsu.reader.ui.pager.webtoon

import android.view.View
import androidx.lifecycle.LifecycleOwner
import org.koitharu.kotatsu.core.exceptions.resolve.ExceptionResolver
import org.koitharu.kotatsu.core.os.NetworkState
import org.koitharu.kotatsu.databinding.ItemPageWebtoonBinding
import org.koitharu.kotatsu.reader.domain.PageLoader
import org.koitharu.kotatsu.reader.ui.config.ReaderSettings
import org.koitharu.kotatsu.reader.ui.pager.BasePageHolder
import org.koitharu.kotatsu.reader.ui.pager.ReaderPage

class WebtoonHolder(
	owner: LifecycleOwner,
	binding: ItemPageWebtoonBinding,
	loader: PageLoader,
	readerSettingsProducer: ReaderSettings.Producer,
	networkState: NetworkState,
	exceptionResolver: ExceptionResolver,
) : BasePageHolder<ItemPageWebtoonBinding>(
	binding = binding,
	loader = loader,
	readerSettingsProducer = readerSettingsProducer,
	networkState = networkState,
	exceptionResolver = exceptionResolver,
	lifecycleOwner = owner,
) {

	override val ssiv = binding.ssiv

	private val pendingScroll = WebtoonPendingScroll()

	init {
		bindingInfo.progressBar.setVisibilityAfterHide(View.GONE)
	}

	override fun onBind(data: ReaderPage) {
		super.onBind(data)
		pendingScroll.bind(data.chapterId, data.id)
	}

	override fun onRecycled() {
		pendingScroll.clear()
		super.onRecycled()
	}

	override fun onReady() {
		binding.ssiv.colorFilter = settings.colorFilter?.toColorFilter()
		with(binding.ssiv) {
			scrollTo(
				pendingScroll.take() ?: when {
					// also re-run on quality/settings changes: a page cut by the top edge must show its bottom
					itemView.top < 0 -> getScrollRange()
					itemView.top > 0 -> 0
					else -> getScroll()
				},
			)
		}
	}

	fun getScrollY() = pendingScroll.peek() ?: binding.ssiv.getScroll()

	fun restoreScroll(scroll: Int) {
		pendingScroll.set(scroll)
		if (binding.ssiv.isReady) {
			pendingScroll.take()?.let(binding.ssiv::scrollTo)
		}
	}

	override fun onBeforeMemoryTrim() {
		if (ssiv.isReady) {
			pendingScroll.set(ssiv.getScroll())
		}
	}
}
