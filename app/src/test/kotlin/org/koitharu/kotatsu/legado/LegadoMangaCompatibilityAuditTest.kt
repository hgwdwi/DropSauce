package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.StandardOpenOption

class LegadoMangaCompatibilityAuditTest {
    private fun fixture(): JsonObject = Json.parseToJsonElement("""
        {
          "bookSourceName": "private-name-marker",
          "bookSourceUrl": "https://private-origin.test/",
          "bookSourceType": 2,
          "searchUrl": "/search?q={{key}}",
          "ruleSearch": {"bookList":"@css:.book","name":"@css:a@text","bookUrl":"@css:a@href"},
          "ruleToc": {"chapterList":"@css:.chapter","chapterName":"@css:a@text","chapterUrl":"@css:a@href"},
          "ruleContent": {"content":"@css:.reader img@src"}
        }
    """.trimIndent()) as JsonObject

    @Test fun batchReportUsesOriginalOrdinalAndNeverIncludesRawValues() {
        val source = fixture()
        val novel = JsonObject(source + ("bookSourceType" to JsonPrimitive(0)))
        val blocked = JsonObject(source + ("header" to JsonPrimitive("secret-marker")) +
            ("ruleContent" to JsonObject(mapOf("content" to JsonPrimitive("@js:private-script-marker")))))
        val ambiguous = JsonObject(novel + ("bookSourceGroup" to JsonPrimitive("漫画")))
        val report = LegadoMangaCompatibilityAudit.inspect(JsonArray(listOf(novel, source, blocked, ambiguous)).toString())
        assertEquals(JsonPrimitive(4), report["sourceCount"])
        assertEquals(JsonPrimitive(3), report["candidateCount"])
        assertEquals(JsonPrimitive(1), report["staticConvertibleCount"])
        assertEquals(JsonPrimitive(2), report["blockedCount"])
        assertEquals(JsonPrimitive(false), report["liveReadingVerified"])
        val rows = report["rows"] as JsonArray
        assertEquals(listOf(2, 3, 4).map { JsonPrimitive(it) }, rows.map { (it as JsonObject)["sourceOrdinal"] })
        val codes = (rows[1] as JsonObject)["blockers"] as JsonArray
        assertTrue(JsonPrimitive("source.header") in codes)
        assertTrue(JsonPrimitive("pages.image_rule") in codes)
        assertTrue(JsonPrimitive("media.explicit_type") in ((rows[2] as JsonObject)["blockers"] as JsonArray))
        for (marker in listOf("private-name-marker", "private-origin.test", "secret-marker", "private-script-marker")) {
            assertFalse(report.toString().contains(marker))
        }
    }

    @Test fun rejectsInvalidInputAndReportsMultipleStages() {
        for (raw in listOf("[]", "[1]", "null", " ".repeat(LegadoMangaCompatibilityAudit.MAX_BYTES + 1))) {
            assertTrue(runCatching { LegadoMangaCompatibilityAudit.inspect(raw) }.isFailure)
        }
        val source = JsonObject(fixture() + ("searchUrl" to JsonPrimitive("/dynamic")) +
            ("ruleToc" to JsonObject(emptyMap())))
        val issues = LegadoStaticMangaConverter.blockers(source)
        assertTrue("search.request" in issues)
        assertTrue("chapters.rows" in issues)
        assertTrue("chapters.title" in issues)
        assertTrue("chapters.link" in issues)
    }

    /** Deliberately opt-in, local only. Standard CI never consumes private source files. */
    @Test fun localPrivateAudit() {
        assumeTrue(System.getenv("DS_MANGA_AUDIT_CONFIRM") == "LOCAL_ONLY")
        check(System.getenv("CI").isNullOrBlank()) { "Private audit cannot run in CI" }
        val input = File(checkNotNull(System.getenv("DS_MANGA_AUDIT_INPUT"))).canonicalFile
        val output = File(checkNotNull(System.getenv("DS_MANGA_AUDIT_OUTPUT"))).canonicalFile
        val root = generateSequence(File(System.getProperty("user.dir")).canonicalFile) { it.parentFile }
            .firstOrNull { File(it, ".git").exists() } ?: error("Checkout root unavailable")
        check(!output.toPath().startsWith(root.toPath())) { "Report must be outside checkout" }
        check(input != output && input.isFile && !output.exists() && output.parentFile.isDirectory) {
            "Choose an existing input and new external report path"
        }
        val report = runCatching {
            val bytes = input.inputStream().use { it.readNBytes(LegadoMangaCompatibilityAudit.MAX_BYTES + 1) }
            require(bytes.size in 1..LegadoMangaCompatibilityAudit.MAX_BYTES)
            val raw = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
            LegadoMangaCompatibilityAudit.inspect(raw).toString()
        }.getOrElse { error("Private input rejected; no source values logged") }
        runCatching {
            Files.write(output.toPath(), report.toByteArray(Charsets.UTF_8), StandardOpenOption.CREATE_NEW,
                StandardOpenOption.WRITE)
        }.getOrElse { error("Could not create private report") }
    }
}
