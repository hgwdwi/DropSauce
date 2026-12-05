package org.koitharu.kotatsu.comic.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ComicSourceHealthReportJsonTest {

    @Test fun exportsOnlySafeStructuredFields() {
        val report = ComicSourceHealthReport(
            sourceId = "custom:private-source-id",
            sourceName = "Source A",
            overall = ComicHealthOverall.PARTIAL,
            stages = listOf(
                ComicHealthStage("search", ComicHealthStatus.PASS, "private query https://private.example", 2),
                ComicHealthStage("image", ComicHealthStatus.RESOLVED_ONLY, "token=private-secret"),
            ),
        )

        val json = buildComicSourceHealthReportJson(listOf(report))

        assertEquals(
            """{"schemaVersion":1,"sourceCount":1,"sources":[{"sourceName":"Source A","overall":"PARTIAL","stages":[{"name":"search","status":"PASS","itemCount":2},{"name":"image","status":"RESOLVED_ONLY","itemCount":0}]}]}""",
            json,
        )
        assertFalse(json.contains("private-source-id"))
        assertFalse(json.contains("private.example"))
        assertFalse(json.contains("private query"))
        assertFalse(json.contains("private-secret"))

        val namedWithUrl = report.copy(sourceName = "Source B https://private.example/path")
        val sanitized = buildComicSourceHealthReportJson(listOf(namedWithUrl))
        assertTrue(sanitized.contains("Source B [URL redacted]"))
        assertFalse(sanitized.contains("private.example"))
    }

    @Test fun escapesQuotesBackslashesAndControlCharacters() {
        val report = ComicSourceHealthReport(
            sourceId = "fixture",
            sourceName = "A \"quoted\"\\source\n\u0001",
            overall = ComicHealthOverall.FAIL,
            stages = listOf(
                ComicHealthStage("search", ComicHealthStatus.FAIL, "ignored"),
            ),
        )

        val json = buildComicSourceHealthReportJson(listOf(report))

        assertTrue(json.contains("A \\\"quoted\\\"\\\\source\\n\\u0001"))
    }

    @Test fun rejectsEmptyAndOversizedReportBatches() {
        assertTrue(runCatching { buildComicSourceHealthReportJson(emptyList()) }.isFailure)
        val one = ComicSourceHealthReport(
            sourceId = "fixture",
            sourceName = "Fixture",
            overall = ComicHealthOverall.PASS,
            stages = listOf(ComicHealthStage("search", ComicHealthStatus.PASS, "ok", 1)),
        )
        assertTrue(runCatching {
            buildComicSourceHealthReportJson(List(6) { one })
        }.isFailure)
    }
}
