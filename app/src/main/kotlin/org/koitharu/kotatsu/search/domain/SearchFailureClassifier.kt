package org.koitharu.kotatsu.search.domain

import eu.kanade.tachiyomi.network.HttpException
import org.koitharu.kotatsu.core.exceptions.CloudFlareProtectedException
import org.koitharu.kotatsu.core.exceptions.InteractiveActionRequiredException
import org.koitharu.kotatsu.core.exceptions.ProxyConfigException
import org.koitharu.kotatsu.core.exceptions.UnsupportedSourceException
import org.koitharu.kotatsu.parsers.exception.AuthRequiredException
import org.koitharu.kotatsu.parsers.exception.NotFoundException
import org.koitharu.kotatsu.parsers.exception.ParseException
import org.koitharu.kotatsu.parsers.exception.TooManyRequestExceptions
import kotlinx.serialization.SerializationException
import org.koitharu.kotatsu.legado.LegadoSourceFailure
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException
import java.util.Collections
import java.util.IdentityHashMap
import kotlin.coroutines.cancellation.CancellationException

internal enum class SearchFailure {
    CANCELLED, TIMEOUT, DNS, CONNECTION, TLS, PROXY, AUTHENTICATION, INTERACTIVE,
    FORBIDDEN, RATE_LIMIT, NOT_FOUND, SERVER, PARSE, UNSUPPORTED, IO, UNKNOWN;

    companion object {
        fun fromHttp(code: Int): SearchFailure = when (code) {
            401 -> AUTHENTICATION
            403 -> FORBIDDEN
            404, 410 -> NOT_FOUND
            408, 504 -> TIMEOUT
            429 -> RATE_LIMIT
            in 500..599 -> SERVER
            else -> UNKNOWN
        }

        fun classify(error: Throwable): SearchFailure {
            val seen = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
            var current: Throwable? = error
            var fallback = UNKNOWN
            repeat(12) {
                val cause = current ?: return fallback
                if (!seen.add(cause)) return fallback
                when (cause) {
                    is CancellationException -> return CANCELLED
                    is SocketTimeoutException -> return TIMEOUT
                    is UnknownHostException -> return DNS
                    is ConnectException, is NoRouteToHostException -> return CONNECTION
                    is SSLException, is CertificateException -> return TLS
                    is ProxyConfigException -> return PROXY
                    is AuthRequiredException -> return AUTHENTICATION
                    is CloudFlareProtectedException, is InteractiveActionRequiredException -> return INTERACTIVE
                    is TooManyRequestExceptions -> return RATE_LIMIT
                    is NotFoundException -> return NOT_FOUND
                    is LegadoSourceFailure -> return cause.reason
                    is HttpException -> return fromHttp(cause.code)
                    is ParseException, is SerializationException -> return PARSE
                    is UnsupportedSourceException -> return UNSUPPORTED
                    is IOException -> fallback = IO
                }
                current = cause.cause
            }
            return fallback
        }
    }
}
