package io.github.hgwdwi.tsubakireader.next.source

import java.nio.charset.StandardCharsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LegadoSourcePackImporterTest {
    @Test
    fun preservesOriginalFieldsAndDisablesImportedSources() {
        val json = """
            [
              {
                "bookSourceName": "示例小说源",
                "bookSourceUrl": "https://example.org",
                "bookSourceType": 0,
                "enabled": true,
                "unknownFutureField": {"keep": "value"}
              }
            ]
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)

        val (records, invalidUrls, originalEnabled) = LegadoSourcePackImporter.parse(json)
        val record = records.single()

        assertEquals(1, records.size)
        assertEquals(0, invalidUrls)
        assertEquals(1, originalEnabled)
        assertTrue(record.originalEnabled)
        assertFalse(record.enabled)
        assertTrue(record.rawJson.contains("unknownFutureField"))
        assertEquals("IMPORTED_UNVERIFIED", record.verificationState)
    }

    @Test
    fun rejectsNonHttpUrlsWithoutDroppingTheOriginalRecord() {
        val json = """
            [
              {
                "bookSourceName": "不安全来源",
                "bookSourceUrl": "file:///etc/passwd",
                "bookSourceType": 0,
                "enabled": true
              }
            ]
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)

        val (records, invalidUrls, _) = LegadoSourcePackImporter.parse(json)

        assertEquals(1, records.size)
        assertEquals(1, invalidUrls)
        assertEquals("INVALID_URL", records.single().verificationState)
        assertFalse(records.single().enabled)
    }

    @Test
    fun rejectsOversizedPacks() {
        val oversized = ByteArray(LegadoSourcePackImporter.MAX_BYTES + 1) { 0x20 }
        val failure = runCatching { LegadoSourcePackImporter.parse(oversized) }
        assertTrue(failure.isFailure)
    }
}
