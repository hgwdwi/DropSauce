package eu.kanade.tachiyomi.network.interceptor

import android.content.Context
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import okhttp3.Headers
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Minimal Mihon-compatible WebView interceptor base. It keeps WebView work on the main thread
 * and only forwards safe request headers into WebView.
 */
abstract class WebViewInterceptor(
    private val context: Context,
    private val defaultUserAgentProvider: () -> String,
) : Interceptor {

    abstract fun shouldIntercept(response: Response): Boolean
    abstract fun intercept(chain: Interceptor.Chain, request: Request, response: Response): Response

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        if (!shouldIntercept(response) || WebView.getCurrentWebViewPackage() == null) return response
        runCatching { WebSettings.getDefaultUserAgent(context) }
        return intercept(chain, request, response)
    }

    protected fun parseHeaders(headers: Headers): Map<String, String> =
        headers
            .filter { (name, value) -> isRequestHeaderSafe(name, value) }
            .groupBy(keySelector = { (name, _) -> name }) { (_, value) -> value }
            .mapValues { it.value.firstOrNull().orEmpty() }

    protected fun CountDownLatch.awaitFor30Seconds() {
        await(30, TimeUnit.SECONDS)
    }

    protected fun createWebView(request: Request): WebView =
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            settings.userAgentString = request.header("User-Agent") ?: defaultUserAgentProvider()
        }

    private fun isRequestHeaderSafe(rawName: String, rawValue: String): Boolean {
        val name = rawName.lowercase(Locale.ENGLISH)
        val value = rawValue.lowercase(Locale.ENGLISH)
        if (name in UNSAFE_HEADER_NAMES || name.startsWith("proxy-")) return false
        if (name == "connection" && value == "upgrade") return false
        return true
    }

    private companion object {
        val UNSAFE_HEADER_NAMES = listOf(
            "content-length", "host", "trailer", "te", "upgrade", "cookie2",
            "keep-alive", "transfer-encoding", "set-cookie",
        )
    }
}
