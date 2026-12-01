package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.*
import org.junit.Test

class WorkshopAiTransportTest {
    private val candidates = WorkshopAiProtocol.Candidates(
        listOf(WorkshopHtmlAnalyzer.ListCandidate(".book", "a", "a", 2, listOf("private title"))),
        listOf(WorkshopHtmlAnalyzer.ListCandidate(".chapter", "a", "a", 2, listOf("private chapter"))),
        listOf(WorkshopHtmlAnalyzer.ContentCandidate("#content", 100, 2, "private prose"))
    )

    @Test fun endpointPathsAndAuthorizationAreExplicit() {
        val config = WorkshopAiTransport.Config.create("https://api.example/v1/", "model", "secret", false)
        val request = config.request("chat/completions").build()
        assertEquals("https://api.example/v1/chat/completions", request.url.toString())
        assertEquals("Bearer secret", request.header("Authorization"))
        assertEquals("https://api.example/v1/models", config.request("models").build().url.toString())
        assertTrue(runCatching { config.request("other") }.isFailure)
    }

    @Test fun localHttpRequiresConsentAndNoCredentials() {
        for (host in listOf("127.0.0.1", "192.168.1.10", "10.0.0.2", "172.16.0.1", "100.64.0.1")) {
            val url = "http://$host:8080/v1"
            val config = WorkshopAiTransport.Config.create(url, "local", "", true)
            assertNull(config.request("models").build().header("Authorization"))
            assertTrue(runCatching { WorkshopAiTransport.Config.create(url, "local", "secret", true) }.isFailure)
            assertTrue(runCatching { WorkshopAiTransport.Config.create(url, "local", "", false) }.isFailure)
        }
        for (url in listOf("http://public.example/v1", "http://8.8.8.8/v1", "http://172.32.0.1/v1")) {
            assertTrue(runCatching { WorkshopAiTransport.Config.create(url, "model", "", true) }.isFailure)
        }
    }

    @Test fun rejectsEmbeddedCredentialsQueryAndMalformedKey() {
        for (url in listOf("https://user:pass@api.example/v1", "https://api.example/v1?k=secret",
            "https://api.example/v1#anchor")) {
            assertTrue(runCatching { WorkshopAiTransport.Config.create(url, "model", "", false) }.isFailure)
        }
        assertTrue(runCatching { WorkshopAiTransport.Config.create("https://api.example/v1", "model", "bad\nkey", false) }.isFailure)
    }

    @Test fun payloadContainsOnlyStructuralCandidateData() {
        val raw = WorkshopAiTransport.payload("test-model", candidates)
        val obj = WorkshopAiTransport.parse(raw)
        assertEquals(JsonPrimitive("test-model"), obj["model"])
        assertEquals(JsonPrimitive(false), obj["stream"])
        assertFalse(raw.contains("private title"))
        assertFalse(raw.contains("private chapter"))
        assertFalse(raw.contains("private prose"))
    }

    @Test fun rejectsIncompleteOrOversizedResponses() {
        val valid = """{"choices":[{"finish_reason":"stop","message":{"content":"{}"}}]}"""
        assertEquals("{}", WorkshopAiTransport.extract(WorkshopAiTransport.parse(valid)))
        for (raw in listOf(valid.replace("stop", "length"), valid.replace("stop", "tool_calls"),
            valid.replace("{}", "x".repeat(1025)), """{"choices":[]}""")) {
            assertTrue(runCatching { WorkshopAiTransport.extract(WorkshopAiTransport.parse(raw)) }.isFailure)
        }
        assertTrue(runCatching { WorkshopAiTransport.parse("[".repeat(25) + "]".repeat(25)) }.isFailure)
        assertTrue(runCatching { WorkshopAiTransport.parse("x".repeat(262145)) }.isFailure)
    }
}
