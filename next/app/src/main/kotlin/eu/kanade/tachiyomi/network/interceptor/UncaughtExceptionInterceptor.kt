package eu.kanade.tachiyomi.network.interceptor

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/**
 * Mihon extension compatibility: wrap non-I/O exceptions thrown by extension interceptors so
 * source retry/Rx code receives the IOException contract expected by the host.
 */
class UncaughtExceptionInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        return try {
            chain.proceed(chain.request())
        } catch (error: Exception) {
            if (error is IOException) throw error
            throw IOException(error)
        }
    }
}
