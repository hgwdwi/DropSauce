package org.koitharu.kotatsu.opds

import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.Request

/** Credentials are session-only; never serialize, log, or pass to browser intents. */
internal class OpdsSession private constructor(
    private val origin: HttpUrl,
    private val authorization: String,
) {
    fun authorize(request: Request.Builder, url: HttpUrl): Request.Builder {
        require(url.isHttps && url.host == origin.host && url.port == origin.port &&
            url.username.isEmpty() && url.password.isEmpty()) { "OPDS authentication origin mismatch" }
        return request.header("Authorization", authorization)
    }

    companion object {
        fun create(endpoint: String, username: String, password: String): OpdsSession {
            val url = OpdsCatalog.secureUrl(endpoint)
            require(username.isNotBlank() && username.length <= 256 && password.length <= 1024)
            require(':' !in username && username.none { it.isISOControl() } && password.none { it.isISOControl() })
            return OpdsSession(url, Credentials.basic(username, password, Charsets.UTF_8))
        }
    }
}
