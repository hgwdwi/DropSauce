package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.security.MessageDigest

/** Explicitly local diagnostic: no HTTP reader, source store, JS host, or credentials. */
class LocalSourceCompatibilityAuditTest {
    private val fixture = """
        {"bookSourceName":"Fixture","bookSourceUrl":"https://example.com",
         "searchUrl":"/search?q={{key}}",
         "ruleSearch":{"bookList":"@css:.book","name":"@css:h2@text","bookUrl":"@css:a@href"},
         "ruleToc":{"chapterList":"@css:.chapter","chapterName":"@css:a@text","chapterUrl":"@css:a@href"},
         "ruleContent":{"content":"@css:#content@html"}}
    """.trimIndent()

    @Test fun mangaCandidatesAreProjectedThroughProductionConverterWithoutLeakingRules() {
        val manga = """
            {"bookSourceName":"Private Manga Fixture","bookSourceUrl":"https://manga.example",
             "bookSourceType":2,"bookSourceGroup":"漫画","enabledCookieJar":false,
             "searchUrl":"/search?q={{key}}",
             "ruleSearch":{"bookList":"@css:.book","name":"@css:h2@text","bookUrl":"@css:a@href"},
             "ruleToc":{"chapterList":"@css:.chapter","chapterName":"@css:a@text","chapterUrl":"@css:a@href"},
             "ruleContent":{"content":"@css:.reader img@src"}}
        """.trimIndent()
        val result = report("[$manga]".toByteArray(Charsets.UTF_8))
        assertEquals("1", result["mangaCandidateCount"]!!.jsonPrimitive.content)
        assertEquals("1", result["mangaStaticConvertibleCount"]!!.jsonPrimitive.content)
        assertEquals("0", result["mangaBlockedCount"]!!.jsonPrimitive.content)
        assertFalse(result.toString().contains("Private Manga Fixture"))
        assertFalse(result.toString().contains("https://manga.example"))
        assertFalse(result.toString().contains("@css:"))
    }

    @Test fun fixtureReportsCompatibleAndBlockedEntriesSeparately() {
        val other = fixture.replace("https://example.com", "https://other.example")
            .replace("\"bookSourceName\"", "\"loginUrl\":\"@js:neverExecute()\",\"bookSourceName\"")
        val raw = "[$fixture,$other]".toByteArray(Charsets.UTF_8)
        val report = report(raw)
        assertEquals("2", report["total"]!!.jsonPrimitive.content)
        assertEquals("1", report["staticCompatible"]!!.jsonPrimitive.content)
        assertEquals("1", report["blocked"]!!.jsonPrimitive.content)
        assertEquals("false", report["liveReadingVerified"]!!.jsonPrimitive.content)
        assertFalse(report.toString().contains("https://example.com"))
        assertFalse(report.toString().contains("/login"))
    }

    @Test fun reportUsesOnlyKnownIssueCodesAndNeverLeaksArbitraryFieldNames() {
        val privateField = "private-field-name-should-not-appear"
        val other = fixture.replace("https://example.com", "https://other.example")
            .replace("\"bookList\":", "\"$privateField\":\"secret-value\",\"bookList\":")
        val result = report("[$fixture,$other]".toByteArray(Charsets.UTF_8))
        assertEquals("2", result["total"]!!.jsonPrimitive.content)
        assertEquals("1", result["staticCompatible"]!!.jsonPrimitive.content)
        assertEquals("1", result["blocked"]!!.jsonPrimitive.content)
        assertTrue(result.toString().contains("UNIMPLEMENTED_OPTIONAL_RULE.ruleSearch.OTHER"))
        assertFalse(result.toString().contains(privateField))
        assertFalse(result.toString().contains("secret-value"))
    }

    @Test fun auditUserSelectedLocalFile() {
        val input = System.getenv("DROPSAUCE_SOURCE_AUDIT_INPUT")
        val output = System.getenv("DROPSAUCE_SOURCE_AUDIT_OUTPUT")
        assumeTrue("Explicit local file audit not requested", input != null || output != null)
        require(!input.isNullOrBlank() && !output.isNullOrBlank()) { "Both audit paths are required" }
        val inputPath = Path.of(input).toAbsolutePath().normalize()
        val outputPath = Path.of(output).toAbsolutePath().normalize()
        require(inputPath != outputPath && Files.isRegularFile(inputPath))
        require(!Files.exists(outputPath)) { "Audit output must be a new file" }
        val bytes = Files.newInputStream(inputPath).use { it.readNBytes(MAX_BYTES + 1) }
        val result = report(bytes)
        Files.writeString(outputPath, result.toString() + "\n", Charsets.UTF_8,
            StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)
        // Never log names, URLs, rules, credentials or input content to Gradle.
        assertTrue(Files.size(outputPath) > 0)
    }

    private fun report(raw: ByteArray) = run {
        require(raw.size in 1..MAX_BYTES) { "Source export exceeds size limit" }
        val text = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(raw)).toString()
        val entries = LegadoSourcePreflight.inspect(text)
        val mangaRows = MangaBatchConversionReview.inspect(entries)
        val mangaProjection = mangaRows.map { row ->
            val ordinal = entries.indexOfFirst { it.original == row.source.original } + 1
            val adapterStatus = when (row.source.name) {
                "🌈读漫屋" -> "NATIVE_ADAPTER_IMPLEMENTED_LIVE_UNVERIFIED"
                "🌈绅士漫画" -> "NATIVE_ADAPTER_IMPLEMENTED_LIVE_UNVERIFIED"
                "再漫画" -> "AUTHOR_PERMISSION_REQUIRED"
                else -> "MANUAL_REVIEW_REQUIRED"
            }
            buildJsonObject {
                put("index", ordinal)
                put("kind", LegadoMediaClassification.classify(row.source.original).name)
                put("enabled", row.source.enabled)
                put("staticConvertible", row.raw != null)
                put("adapterStatus", adapterStatus)
                put("blockers", JsonArray(row.blockers.map {
                    if (it.matches(Regex("[A-Za-z0-9_.]{1,128}"))) it else "OTHER"
                }.distinct().map(::JsonPrimitive)))
            }
        }
        val codes = entries.map { entry -> entry.issues.map(::issueCode).distinct() }
        val issueCounts = codes.flatten().groupingBy { it }.eachCount()
        val stageCounts = codes.flatMap { row -> row.map(::issueStage).distinct() }.groupingBy { it }.eachCount()
        val inactiveCounts = entries.flatMap { it.inactiveFeatures.distinct() }.groupingBy { it }.eachCount()
        buildJsonObject {
            put("schemaVersion", 2)
            put("auditKind", "PRODUCTION_PREFLIGHT_STATIC_ONLY")
            put("productionParserExecuted", true)
            put("inputSha256", MessageDigest.getInstance("SHA-256").digest(raw).joinToString("") {
                "%02x".format(it.toInt() and 0xff)
            })
            put("inputBytes", raw.size)
            put("total", entries.size)
            put("uniqueRawUrls", entries.map { it.url }.distinct().size)
            put("enabled", entries.count { it.enabled })
            put("disabled", entries.count { !it.enabled })
            put("enabledBlocked", entries.count { it.enabled && !it.supportedSubset })
            put("staticCompatible", entries.count { it.supportedSubset })
            put("enabledStaticCompatible", entries.count { it.enabled && it.supportedSubset })
            put("blocked", entries.count { !it.supportedSubset })
            put("inactiveFeaturesPresent", entries.count { it.inactiveFeatures.isNotEmpty() })
            put("liveReadingVerified", false)
            put("networkRequests", 0)
            put("mangaCandidateCount", mangaRows.size)
            put("mangaStaticConvertibleCount", mangaRows.count { it.raw != null })
            put("mangaBlockedCount", mangaRows.count { it.raw == null })
            put("mangaCandidates", JsonArray(mangaProjection))
            put("issueCounts", buildJsonObject { issueCounts.toSortedMap().forEach { (k, v) -> put(k, v) } })
            put("blockedStageCounts", buildJsonObject { stageCounts.toSortedMap().forEach { (k, v) -> put(k, v) } })
            put("inactiveFeatureCounts", buildJsonObject { inactiveCounts.toSortedMap().forEach { (k, v) -> put(k, v) } })
            put("entries", JsonArray(entries.mapIndexed { index, entry ->
                buildJsonObject {
                    // Entry order maps back to the original export without exposing names or URLs.
                    put("index", index + 1)
                    put("enabled", entry.enabled)
                    put("staticCompatible", entry.supportedSubset)
                    put("issues", JsonArray(codes[index].map(::JsonPrimitive)))
                    put("blockedStages", JsonArray(codes[index].map(::issueStage).distinct().map(::JsonPrimitive)))
                    put("inactiveFeatures", JsonArray(entry.inactiveFeatures.map(::JsonPrimitive)))
                }
            }))
        }
    }

    // Production preflight may include arbitrary input-controlled optional field names.
    // The shareable audit report emits only bounded, allowlisted diagnostics.
    private fun issueCode(issue: String): String {
        return when (issue) {
            "Missing bookSourceName" -> "SOURCE_IDENTITY.MISSING_NAME"
            "Invalid bookSourceUrl" -> "SOURCE_IDENTITY.INVALID_URL"
            "Duplicate bookSourceUrl" -> "SOURCE_IDENTITY.DUPLICATE_URL"
            "Not a text novel source" -> "SOURCE_TYPE.NON_TEXT"
            "Manga group requires separate adapter review" -> "SOURCE_TYPE.MANGA_REVIEW"
            "Unsupported searchUrl or request headers" -> "REQUEST.UNSUPPORTED_TEMPLATE_OR_HEADERS"
            else -> {
                val prefix = when {
                    issue.startsWith("Optional rule not implemented: ") -> "UNIMPLEMENTED_OPTIONAL_RULE"
                    issue.startsWith("Missing ") -> "MISSING_RULE"
                    issue.startsWith("Unsupported ") -> "UNSUPPORTED_RULE"
                    else -> return "OTHER"
                }
                val field = issue.substringAfter(if (prefix == "UNIMPLEMENTED_OPTIONAL_RULE") ": " else " ")
                if (field in topLevelBlockers) return "TOP_LEVEL.$field"
                val group = field.substringBefore('.')
                if (group !in knownFields) return "OTHER"
                val name = field.substringAfter('.', "")
                val safeName = if (name in knownFields.getValue(group)) name else "OTHER"
                "$prefix.$group.$safeName"
            }
        }
    }

    private fun issueStage(code: String): String = when {
        code.startsWith("SOURCE_IDENTITY.") -> "SOURCE_IDENTITY"
        code.startsWith("SOURCE_TYPE.") -> "SOURCE_TYPE"
        code.startsWith("TOP_LEVEL.") -> "TOP_LEVEL"
        code.startsWith("REQUEST.") -> "SEARCH_REQUEST"
        ".ruleSearch." in code -> "SEARCH_RULES"
        ".ruleBookInfo." in code -> "BOOK_INFO"
        ".ruleToc." in code -> "CHAPTER_DIRECTORY"
        ".ruleContent." in code -> "CHAPTER_CONTENT"
        else -> "OTHER"
    }

    companion object {
        private const val MAX_BYTES = 4 * 1024 * 1024
        private val topLevelBlockers = setOf("jsLib", "loginUrl", "loginUi", "loginCheckJs", "coverDecodeJs", "concurrentRate")
        private val knownFields = mapOf(
            "ruleSearch" to setOf("bookList", "name", "bookUrl", "author", "intro", "lastChapter", "kind", "wordCount", "coverUrl", "checkKeyWord"),
            "ruleBookInfo" to setOf("name", "author", "intro", "lastChapter", "kind", "wordCount", "coverUrl", "tocUrl", "init", "canReName"),
            "ruleToc" to setOf("chapterList", "chapterName", "chapterUrl", "nextTocUrl", "isVolume", "updateTime", "isVip", "preUpdateJs", "formatJs"),
            "ruleContent" to setOf("content", "nextContentUrl", "replaceRegex", "title", "imageStyle", "sourceRegex", "payAction"),
        )
    }
}
