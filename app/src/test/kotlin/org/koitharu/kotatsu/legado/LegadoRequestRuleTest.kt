package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test

class LegadoRequestRuleTest {
    @Test fun canonicalizesInternationalizedSourceHostsAndSameOriginHeaders() {
        val source = buildJsonObject {
            put("bookSourceUrl", "https://例え.テスト")
            put("searchUrl", "/search?q={{key}}")
            put("header", buildJsonObject {
                put("Origin", "https://例え.テスト")
                put("Referer", "https://例え.テスト/reader")
            })
        }
        val spec = LegadoRequestRule.search(source, "小説", 1)
        val expectedHost = "https://例え.テスト".toHttpUrl().host
        assertEquals(expectedHost, spec.url.toHttpUrl().host)
        assertEquals(expectedHost, spec.headers.getValue("origin").toHttpUrl().host)
        assertEquals(expectedHost, spec.headers.getValue("referer").toHttpUrl().host)
        assertEquals("https://$expectedHost", spec.headers.getValue("origin"))
        assertEquals("https://$expectedHost/reader", spec.headers.getValue("referer"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOriginHeaderWithPath() {
        LegadoRequestRule.search(
            buildJsonObject {
                put("bookSourceUrl", "https://example.com")
                put("searchUrl", "/search?q={{key}}")
                put("header", buildJsonObject { put("Origin", "https://example.com/other") })
            },
            "novel",
            1,
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsCredentialBearingReferer() {
        LegadoRequestRule.search(
            buildJsonObject {
                put("bookSourceUrl", "https://example.com")
                put("searchUrl", "/search?q={{key}}")
                put("header", buildJsonObject { put("Referer", "https://user:pass@example.com/reader") })
            },
            "novel",
            1,
        )
    }

    private fun source(search: String, header: String = "{}"): JsonObject =
        buildJsonObject {
            put("bookSourceUrl", "https://example.com")
            put("searchUrl", search)
            put("header", Json.parseToJsonElement(header))
        }

    @Test fun getAndPage() {
        val r = LegadoRequestRule.search(source("/search?q={{key}}&p={{page}}"), "书 名", 2)
        assertEquals("https://example.com/search?q=%E4%B9%A6%20%E5%90%8D&p=2", r.url)
        assertEquals("GET", r.method)
        assertNull(r.body)
    }

    @Test fun staticPostWithLegacyEncodingAndHeaders() {
        val r = LegadoRequestRule.search(source(
            """/search,{"method":"POST","body":"q={{key}}&p={{page}}","charset":"GBK","headers":{"Accept":"application/json"}}""",
            """{"User-Agent":"Fixture"}"""
        ), "中文", 3)
        assertEquals("POST", r.method)
        assertEquals("q=%D6%D0%CE%C4&p=3", r.body)
        assertEquals("Fixture", r.headers["user-agent"])
        assertEquals("application/json", r.headers["accept"])
        assertEquals("GBK", r.charset?.name())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsCrossOrigin() {
        LegadoRequestRule.search(source("https://other.example/?q={{key}}"), "x", 1)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsCredentialHeaders() {
        LegadoRequestRule.search(source("/?q={{key}}", """{"Authorization":"secret"}"""), "x", 1)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsDynamicOptions() {
        LegadoRequestRule.search(source("""/search?q={{key}},{"webView":true}"""), "x", 1)
    }

    @Test fun expandsBoundedPageArithmetic() {
        val r = LegadoRequestRule.search(source("/search?q={{key}}&offset={{page*20}}&index={{page - 1}}"), "x", 3)
        assertEquals("https://example.com/search?q=x&offset=60&index=2", r.url)
        assertTrue(runCatching { LegadoRequestRule.search(source("/?q={{key}}&p={{page/0}}"), "x", 1) }.isFailure)
        assertTrue(runCatching { LegadoRequestRule.search(source("/?q={{key}}&p={{page-9}}"), "x", 1) }.isFailure)
    }
}
