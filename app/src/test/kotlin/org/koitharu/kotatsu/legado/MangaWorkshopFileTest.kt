package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class MangaWorkshopFileTest {
    private val raw = MangaWorkshopSource.template.replace("example.invalid", "comics.example")

    @Test fun portableRoundTripPreservesRulesAndCdn() {
        val payload = MangaWorkshopFile.encode(raw, "https://images.example/")
        val restored = MangaWorkshopFile.read(payload.byteInputStream())
        assertEquals(Json.parseToJsonElement(raw), Json.parseToJsonElement(restored.raw))
        assertEquals("https://images.example/", restored.cdn)
        assertFalse(payload.contains("\"enabled\""))
    }

    @Test fun acceptsExistingBareRulesWithoutCdn() {
        val restored = MangaWorkshopFile.decode(raw)
        assertEquals(Json.parseToJsonElement(raw), Json.parseToJsonElement(restored.raw))
        assertEquals("", restored.cdn)
    }

    @Test fun rejectsInvalidEnvelopeOrOrigin() {
        val payload = MangaWorkshopFile.encode(raw, "")
        for (invalid in listOf(
            payload.replace("\"schemaVersion\":1,\"source\"", "\"schemaVersion\":2,\"source\""),
            payload.replace("\"cdn\":\"\"", "\"cdn\":\"\",\"enabled\":true"),
            payload.replace("\"cdn\":\"\"", "\"cdn\":\"http://images.example/\""),
            MangaWorkshopSource.template,
            "[]"
        )) assertTrue(runCatching { MangaWorkshopFile.decode(invalid) }.isFailure)
    }

    @Test fun boundedStrictUtf8Read() {
        assertTrue(runCatching { MangaWorkshopFile.read(ByteArray(MangaWorkshopFile.MAX_BYTES + 1).inputStream()) }.isFailure)
        assertTrue(runCatching { MangaWorkshopFile.read(byteArrayOf(0xc3.toByte(), 0x28).inputStream()) }.isFailure)
    }
}
