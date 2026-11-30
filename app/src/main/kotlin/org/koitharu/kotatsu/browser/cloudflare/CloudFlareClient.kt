package org.koitharu.kotatsu.browser.cloudflare

import android.graphics.Bitmap
import android.webkit.WebView
import org.koitharu.kotatsu.browser.BrowserClient
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.koitharu.kotatsu.core.network.webview.adblock.AdBlock

private const val LOOP_COUNTER = 3

open class CloudFlareClient(
	private val callback: CloudFlareActivity,
	adBlock: AdBlock,
	private val targetUrl: String,
	private val oldClearance: String?,
) : BrowserClient(callback, adBlock) {

	private val clearanceMutex = Mutex()
	private var counter = 0
	private var generation = 0L

	override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
		super.onPageStarted(view, url, favicon)
		if (!callback.isBrowserUsable()) return
		val checkGeneration = generation
		callback.lifecycleScope.launch {
			clearanceMutex.withLock {
				if (!callback.isBrowserUsable() || checkGeneration != generation) return@withLock
				val clearance = callback.readClearance(targetUrl)
				if (callback.isBrowserUsable() && checkGeneration == generation) {
					checkClearance(clearance)
				}
			}
		}
	}

	override fun onPageCommitVisible(view: WebView, url: String) {
		super.onPageCommitVisible(view, url)
		callback.onPageLoaded()
	}

	override fun onPageFinished(webView: WebView, url: String) {
		super.onPageFinished(webView, url)
		callback.onPageLoaded()
	}

	fun reset() {
		counter = 0
		generation++
	}

	private fun checkClearance(clearance: String?) {
		if (clearance != null && clearance != oldClearance) {
			callback.onCheckPassed()
		} else {
			counter++
			if (counter >= LOOP_COUNTER) {
				reset()
				callback.onLoopDetected()
			}
		}
	}

	override fun onReceivedError(
		view: WebView?,
		request: android.webkit.WebResourceRequest?,
		error: android.webkit.WebResourceError?
	) {
		// Log errors to help debugging loops
		if (request?.isForMainFrame == true) {
			android.util.Log.w("CloudFlareClient", "WebView error: ${error?.errorCode} - ${error?.description}")
		}
		super.onReceivedError(view, request, error)
	}

}
