package eu.kanade.tachiyomi.network.interceptor

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.content.ContextCompat
import eu.kanade.tachiyomi.network.AndroidCookieJar
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import org.jsoup.Jsoup
import java.io.IOException
import java.util.concurrent.CountDownLatch

/**
 * Mihon-compatible Cloudflare challenge handler used by KeiSource-based extensions.
 * It solves browser-verifiable challenges in an isolated WebView and shares the Android cookie jar
 * with OkHttp. Interactive challenges are deliberately not auto-clicked.
 */
class CloudflareInterceptor(
    private val context: Context,
    private val cookieManager: AndroidCookieJar,
    defaultUserAgentProvider: () -> String,
) : WebViewInterceptor(context, defaultUserAgentProvider) {

    private val executor = ContextCompat.getMainExecutor(context)

    override fun shouldIntercept(response: Response): Boolean {
        if (response.code !in ERROR_CODES || response.header("Server") !in SERVER_CHECK) return false
        if (response.header("cf-mitigated") == "challenge") return true
        val document = Jsoup.parse(
            response.peekBody(Long.MAX_VALUE).string(),
            response.request.url.toString(),
        )
        return document.getElementById("challenge-error-title") != null ||
            document.getElementById("challenge-error-text") != null
    }

    override fun intercept(
        chain: Interceptor.Chain,
        request: Request,
        response: Response,
    ): Response {
        return try {
            response.close()
            cookieManager.remove(request.url, COOKIE_NAMES, 0)
            val oldCookie = cookieManager.get(request.url).firstOrNull { it.name == "cf_clearance" }
            resolveWithWebView(request, oldCookie)
            chain.proceed(request)
        } catch (error: CloudflareBypassException) {
            throw IOException("Cloudflare bypass failed", error)
        } catch (error: Exception) {
            throw if (error is IOException) error else IOException(error)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun resolveWithWebView(originalRequest: Request, oldCookie: Cookie?) {
        val latch = CountDownLatch(1)
        var webView: WebView? = null
        var challengeFound = false
        var cloudflareBypassed = false
        val requestUrl = originalRequest.url.toString()
        val headers = parseHeaders(originalRequest.headers)

        executor.execute {
            val view = createWebView(originalRequest)
            webView = view
            view.addJavascriptInterface(
                object {
                    @Suppress("unused")
                    @JavascriptInterface
                    fun interactiveDetected() {
                        latch.countDown()
                    }
                },
                "mihon",
            )
            view.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    val newCookie = cookieManager.get(requestUrl.toHttpUrl())
                        .firstOrNull { it.name == "cf_clearance" }
                    if (newCookie != null && newCookie != oldCookie) {
                        cloudflareBypassed = true
                        latch.countDown()
                    }
                    if (url == requestUrl) {
                        if (!challengeFound) {
                            latch.countDown()
                        } else {
                            view.evaluateJavascript(
                                """
                                addEventListener("message", ({data}) => {
                                    if (data?.source === "cloudflare-challenge" && data?.event === "interactiveBegin") {
                                        mihon.interactiveDetected();
                                    }
                                })
                                """.trimIndent(),
                                null,
                            )
                        }
                    }
                }

                override fun onReceivedHttpError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    errorResponse: WebResourceResponse?,
                ) {
                    if (request?.isForMainFrame == true) {
                        if (errorResponse?.statusCode in ERROR_CODES) challengeFound = true
                        else latch.countDown()
                    }
                }
            }
            view.loadUrl(requestUrl, headers)
        }

        latch.awaitFor30Seconds()
        executor.execute {
            webView?.run {
                stopLoading()
                destroy()
            }
        }
        if (!cloudflareBypassed) throw CloudflareBypassException()
    }

    private class CloudflareBypassException : Exception()

    private companion object {
        val ERROR_CODES = listOf(403, 503)
        val SERVER_CHECK = arrayOf("cloudflare-nginx", "cloudflare")
        val COOKIE_NAMES = listOf("cf_clearance")
    }
}
