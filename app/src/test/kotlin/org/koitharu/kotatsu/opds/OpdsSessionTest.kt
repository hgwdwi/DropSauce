package org.koitharu.kotatsu.opds

import okhttp3.Request
import org.junit.Assert.*
import org.junit.Test

class OpdsSessionTest {
    private val root = "https://library.example/opds"
    private fun request(session: OpdsSession, raw: String): Request {
        val url = OpdsCatalog.secureUrl(raw)
        return session.authorize(Request.Builder().url(url), url).build()
    }

    @Test
    fun attachesCredentialsOnlyWithinSameHttpsOrigin() {
        val session = OpdsSession.create(root, "user", "pass")
        assertEquals("Basic dXNlcjpwYXNz", request(session, root).header("Authorization"))
        assertEquals("Basic dXNlcjpwYXNz", request(session, "https://library.example/books/1").header("Authorization"))
        for (url in listOf("https://different.example/opds", "https://library.example:8443/opds", "http://library.example/opds")) {
            assertTrue(runCatching { request(session, url) }.isFailure)
        }
    }

    @Test
    fun rejectsMalformedCredentials() {
        for (username in listOf("", "bad:user", "bad\nuser")) {
            assertTrue(runCatching { OpdsSession.create(root, username, "pass") }.isFailure)
        }
        assertTrue(runCatching { OpdsSession.create(root, "user", "bad\rpassword") }.isFailure)
    }
}
