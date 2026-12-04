package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class LegadoCookiePolicyTest {
    private val url = "https://example.com/reader".toHttpUrl()

    private fun source(flag: String? = null): JsonObject {
        val suffix = if (flag == null) "" else ",\"enabledCookieJar\":$flag"
        return Json.parseToJsonElement("""{"bookSourceName":"fixture","bookSourceUrl":"https://example.com/"$suffix}""") as JsonObject
    }

    private fun cookie(value: String) = Cookie.Builder()
        .name("session").value(value).hostOnlyDomain("example.com").path("/")
        .expiresAt(System.currentTimeMillis() + 60_000).secure().build()

    @Test fun explicitFalseUsesNoCookiesAndNeverPersistsSetCookie() {
        val directory = Files.createTempDirectory("legado-cookie-disabled").toFile()
        try {
            val mutable = LegadoCookiePolicy.createJar(source("false"), directory, "https://example.com/")
            assertNull(mutable)
            val jar = LegadoCookiePolicy.clientJar(mutable)
            assertSame(CookieJar.NO_COOKIES, jar)
            jar.saveFromResponse(url, listOf(cookie("should-not-save")))
            assertTrue(jar.loadForRequest(url).isEmpty())
            assertTrue(directory.listFiles().orEmpty().isEmpty())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun explicitTrueUsesPersistentPerSourceJar() {
        val directory = Files.createTempDirectory("legado-cookie-enabled").toFile()
        try {
            val source = source("true")
            val jar = requireNotNull(LegadoCookiePolicy.createJar(source, directory, "https://example.com/source-a"))
            jar.saveFromResponse(url, listOf(cookie("persist")))
            assertEquals("persist", jar.loadForRequest(url).single().value)
            assertEquals(1, directory.listFiles().orEmpty().count { it.extension == "json" })
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun missingOrNullFlagPreservesLegacyEnabledDefault() {
        val directory = Files.createTempDirectory("legado-cookie-default").toFile()
        try {
            assertNotNull(LegadoCookiePolicy.createJar(source(), directory, "https://example.com/"))
            assertNotNull(LegadoCookiePolicy.createJar(source("null"), directory, "https://example.com/"))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun malformedFlagIsRejectedBySourcePreflight() {
        val fixture = """
            {
              "bookSourceName":"Fixture","bookSourceUrl":"https://example.com/",
              "searchUrl":"/search?q={{key}}",
              "ruleSearch":{"bookList":"@css:.book","name":"@css:h2@text","bookUrl":"@css:a@href"},
              "ruleToc":{"chapterList":"@css:.chapter","chapterName":"@css:a@text","chapterUrl":"@css:a@href"},
              "ruleContent":{"content":"@css:#content@html"}
            }
        """.trimIndent()
        val malformed = fixture.dropLast(1) + """, "enabledCookieJar":"false"}"""
        val result = LegadoSourcePreflight.inspect(malformed).single()
        assertTrue(result.issues.contains("Unsupported enabledCookieJar"))
    }
}
