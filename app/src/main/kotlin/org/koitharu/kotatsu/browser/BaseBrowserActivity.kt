package org.koitharu.kotatsu.browser

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.util.Log
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.cancelChildren
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import dagger.hilt.android.AndroidEntryPoint
import org.koitharu.kotatsu.core.model.MangaSource
import org.koitharu.kotatsu.core.nav.AppRouter
import org.koitharu.kotatsu.core.network.proxy.ProxyProvider
import org.koitharu.kotatsu.core.network.webview.adblock.AdBlock
import org.koitharu.kotatsu.core.parser.MangaRepository
import org.koitharu.kotatsu.core.ui.BaseActivity
import org.koitharu.kotatsu.core.ui.util.PredictiveBackCallback
import org.koitharu.kotatsu.core.ui.util.predictiveBackTarget
import org.koitharu.kotatsu.core.util.ext.configureForParser
import org.koitharu.kotatsu.core.util.ext.consumeAll
import org.koitharu.kotatsu.databinding.ActivityBrowserBinding
import org.koitharu.kotatsu.parsers.model.MangaSource
import org.koitharu.kotatsu.parsers.util.nullIfEmpty
import javax.inject.Inject

@AndroidEntryPoint
abstract class BaseBrowserActivity : BaseActivity<ActivityBrowserBinding>() {

	@Inject
	lateinit var proxyProvider: ProxyProvider

	@Inject
	lateinit var mangaRepositoryFactory: MangaRepository.Factory

	@Inject
	lateinit var adBlock: AdBlock

	private var webViewReleased = false
	protected var rendererLost = false
		private set

	/** Main-thread only; never dereference a dead renderer's WebView. */
	internal fun isBrowserUsable(): Boolean =
		hasViewBinding() && !webViewReleased && !isFinishing && !isDestroyed

	internal fun onBrowserRendererGone(view: WebView): Boolean {
		if (hasViewBinding() && view === viewBinding.webView) {
			if (webViewReleased) return true
			rendererLost = true
			webViewReleased = true
			onBackPressedCallback.isEnabled = false
			lifecycleScope.coroutineContext.cancelChildren()
			(view.parent as? ViewGroup)?.removeView(view)
			view.destroy()
			Log.w("BaseBrowserActivity", "WebView renderer exited; closing browser")
			setResult(RESULT_CANCELED)
			finish()
		} else {
			(view.parent as? ViewGroup)?.removeView(view)
			view.destroy()
		}
		return true
	}

	private val onBackPressedCallback = object : PredictiveBackCallback(false) {
		override val backPreviewTarget: View?
			get() = predictiveBackTarget()

		override fun onBackConfirmed() {
			if (isBrowserUsable()) viewBinding.webView.goBack()
		}
	}

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		if (!setContentViewWebViewSafe { ActivityBrowserBinding.inflate(layoutInflater) }) {
			return
		}
		viewBinding.webView.webViewClient = BrowserClient(this, null)
		viewBinding.webView.webChromeClient = ProgressChromeClient(viewBinding.progressBar)
		onBackPressedCallback.isEnabled = viewBinding.webView.canGoBack()
		onBackPressedDispatcher.addCallback(onBackPressedCallback)

		val mangaSource = MangaSource(intent?.getStringExtra(AppRouter.KEY_SOURCE))
		val repository = mangaRepositoryFactory.create(mangaSource)
		val userAgent = intent?.getStringExtra(AppRouter.KEY_USER_AGENT)?.nullIfEmpty()
		viewBinding.webView.configureForParser(userAgent)

		onCreate2(savedInstanceState, mangaSource, repository)
	}

	protected abstract fun onCreate2(
		savedInstanceState: Bundle?,
		source: MangaSource,
		repository: MangaRepository?
	)

	override fun onApplyWindowInsets(
		v: View,
		insets: WindowInsetsCompat
	): WindowInsetsCompat {
		val type = WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
		val barsInsets = insets.getInsets(type)
		if (!isBrowserUsable()) return insets
		viewBinding.webView.updatePadding(
			left = barsInsets.left,
			right = barsInsets.right,
			bottom = barsInsets.bottom,
		)
		viewBinding.appbar.updatePadding(
			left = barsInsets.left,
			right = barsInsets.right,
			top = barsInsets.top,
		)
		return insets.consumeAll(type)
	}

	override fun onPause() {
		if (isBrowserUsable()) viewBinding.webView.onPause()
		super.onPause()
	}

	override fun onResume() {
		super.onResume()
		if (isBrowserUsable()) viewBinding.webView.onResume()
	}

	override fun onDestroy() {
		if (hasViewBinding() && !webViewReleased) {
			webViewReleased = true
			viewBinding.webView.stopLoading()
			(viewBinding.webView.parent as? ViewGroup)?.removeView(viewBinding.webView)
			viewBinding.webView.destroy()
		}
		super.onDestroy()
	}

	open fun onLoadingStateChanged(isLoading: Boolean) {
		if (isBrowserUsable()) viewBinding.progressBar.isVisible = isLoading
	}

	open fun onTitleChanged(title: CharSequence, subtitle: CharSequence?) {
		this.title = title
		supportActionBar?.subtitle = subtitle
	}

	fun onHistoryChanged() {
		onBackPressedCallback.isEnabled = isBrowserUsable() && viewBinding.webView.canGoBack()
	}
}
