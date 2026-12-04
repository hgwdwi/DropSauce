package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.*
import org.junit.Test

class LegadoPublicLoginPolicyTest {
    private val base = "https://example.com/source"

    @Test fun acceptsOnlyUnambiguousSameOriginNonRootLinks() {
        listOf("/login", "/user/sign-in", "https://example.com/login").forEach {
            assertNotNull(LegadoPublicLoginPolicy.parse(base, JsonPrimitive(it)))
        }
        listOf("/", "https://example.com", "//example.com/login", "login", "/login?next=/book",
            "/login#form", "/a/../login", "/%6cogin", "http://example.com/login",
            "https://other.example/login", "https://user:pass@example.com/login",
            "@js:java.ajax('/login')", "/login {{key}}").forEach {
            assertTrue(it, runCatching { LegadoPublicLoginPolicy.parse(base, JsonPrimitive(it)) }.isFailure)
        }
        listOf("true", "{}", "[]", "123").forEach {
            assertTrue(it, runCatching { LegadoPublicLoginPolicy.parse(base, Json.parseToJsonElement(it)) }.isFailure)
        }
        assertNull(LegadoPublicLoginPolicy.parse(base, null))
        assertNull(LegadoPublicLoginPolicy.parse(base, JsonPrimitive("")))
    }

    @Test fun loginMarkerMatchesPathWithTrailingSlashAndQueryButNotOtherPaths() {
        val policy = requireNotNull(LegadoPublicLoginPolicy.parse(base, JsonPrimitive("/login")))
        listOf("https://example.com/login", "https://example.com/login/?next=/book").forEach {
            assertTrue(runCatching { policy.checkRequest(LegadoUrl.parse(it)) }.exceptionOrNull() is java.io.IOException)
        }
        policy.checkRequest(LegadoUrl.parse("https://example.com/login-help"))
        policy.checkRequest(LegadoUrl.parse("https://example.com/search"))
        policy.checkStatus(200)
        assertTrue(runCatching { policy.checkStatus(401) }.exceptionOrNull() is java.io.IOException)
        assertTrue(runCatching { policy.checkStatus(403) }.exceptionOrNull() is java.io.IOException)
    }
}
