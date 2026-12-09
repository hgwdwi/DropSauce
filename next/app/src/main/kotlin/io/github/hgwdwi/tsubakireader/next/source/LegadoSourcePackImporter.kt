package io.github.hgwdwi.tsubakireader.next.source

import io.github.hgwdwi.tsubakireader.next.data.SourceDao
import io.github.hgwdwi.tsubakireader.next.data.SourceRecordEntity
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URI
import java.security.MessageDigest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

data class SourceImportReport(
    val imported: Int,
    val alreadyPresentCount: Int,
    val invalidUrlCount: Int,
    val originalEnabledCount: Int,
    val allDisabled: Boolean,
    val sourcePackHash: String,
    val basicRulesCandidateCount: Int,
    val extendedJsonPostCandidateCount: Int,
    val advancedRulesRequiredCount: Int,
    val missingCoreRulesCount: Int,
    val invalidBaseUrlCount: Int,
    val nonTextSourceCount: Int
)

object LegadoSourcePackImporter {
    const val MAX_BYTES = 8 * 1024 * 1024
    const val MAX_RECORDS = 2_000

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    suspend fun import(input: InputStream, dao: SourceDao): SourceImportReport {
        val bytes = readBounded(input)
        val records = parse(bytes)
        val insertedRows = dao.insertIfAbsent(records.first)
        val insertedCount = insertedRows.count { it != -1L }
        val compatibilityCounts = records.first.groupingBy { it.ruleCompatibility }.eachCount()
        return SourceImportReport(
            imported = insertedCount,
            alreadyPresentCount = records.first.size - insertedCount,
            invalidUrlCount = records.second,
            originalEnabledCount = records.third,
            allDisabled = records.first.none { it.enabled },
            sourcePackHash = sha256(bytes),
            basicRulesCandidateCount = compatibilityCounts[LegadoRuleCompatibility.BASIC_CSS_GET.name] ?: 0,
            extendedJsonPostCandidateCount = compatibilityCounts[LegadoRuleCompatibility.JSON_GET_POST.name] ?: 0,
            advancedRulesRequiredCount = compatibilityCounts[LegadoRuleCompatibility.ADVANCED_RULES_REQUIRED.name] ?: 0,
            missingCoreRulesCount = compatibilityCounts[LegadoRuleCompatibility.MISSING_CORE_RULES.name] ?: 0,
            invalidBaseUrlCount = compatibilityCounts[LegadoRuleCompatibility.INVALID_BASE_URL.name] ?: 0,
            nonTextSourceCount = compatibilityCounts[LegadoRuleCompatibility.NON_TEXT_SOURCE.name] ?: 0
        )
    }

    internal fun parse(bytes: ByteArray): Triple<List<SourceRecordEntity>, Int, Int> {
        require(bytes.isNotEmpty()) { "书源文件为空" }
        require(bytes.size <= MAX_BYTES) { "书源文件超过 8 MiB 限制" }

        val root = json.parseToJsonElement(bytes.decodeToString())
        require(root is JsonArray) { "书源文件必须是 JSON 数组" }
        require(root.size <= MAX_RECORDS) { "书源数量超过限制" }

        val packHash = sha256(bytes)
        var invalidUrls = 0
        var originallyEnabled = 0
        val now = System.currentTimeMillis()

        val records = root.mapIndexedNotNull { index, element ->
            val obj = element as? JsonObject ?: return@mapIndexedNotNull null
            val name = obj["bookSourceName"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val url = obj["bookSourceUrl"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val declaredType = obj["bookSourceType"]?.jsonPrimitive?.intOrNull ?: -1
            val originalEnabled = obj["enabled"]?.jsonPrimitive?.booleanOrNull ?: false
            if (originalEnabled) originallyEnabled++

            val validUrl = isHttpUrl(url)
            if (!validUrl) invalidUrls++

            val compatibility = LegadoRuleCompatibilityAnalyzer.analyze(obj)
            val raw = json.encodeToString(JsonElement.serializer(), element)
            val sourceKey = sha256("$declaredType|$name|$url|$raw".toByteArray())
            val id = sourceKey

            SourceRecordEntity(
                id = id,
                sourceKey = sourceKey,
                name = name.ifBlank { "未命名来源 ${index + 1}" },
                sourceUrl = url,
                declaredType = declaredType,
                originalEnabled = originalEnabled,
                enabled = false,
                classification = if (declaredType == 0) "NOVEL_LEGADO" else "PENDING_REVIEW",
                ruleCompatibility = compatibility.level.name,
                verificationState = if (validUrl) "IMPORTED_UNVERIFIED" else "INVALID_URL",
                rawJson = raw,
                sourcePackHash = packHash,
                sourceIndex = index,
                importedAtEpochMs = now
            )
        }

        return Triple(records, invalidUrls, originallyEnabled)
    }

    private fun readBounded(input: InputStream): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            require(total <= MAX_BYTES) { "书源文件超过 8 MiB 限制" }
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    private fun isHttpUrl(value: String): Boolean = runCatching {
        val uri = URI(value)
        (uri.scheme == "https" || uri.scheme == "http") && !uri.host.isNullOrBlank()
    }.getOrDefault(false)

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
}
