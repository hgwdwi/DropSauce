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
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

data class MangaSourceImportReport(
    val imported: Int,
    val alreadyPresentCount: Int,
    val invalidBaseUrlCount: Int,
    val allDisabled: Boolean,
    val sourcePackHash: String
)

/**
 * Imports only the native manga JSON schema. Legado source exports are rejected instead of
 * being guessed or silently reclassified as manga sources.
 */
object MangaSourcePackImporter {
    const val MAX_BYTES = 8 * 1024 * 1024
    const val MAX_RECORDS = 500

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }

    suspend fun import(input: InputStream, dao: SourceDao): MangaSourceImportReport {
        val bytes = readBounded(input)
        val parsed = parse(bytes)
        val insertedRows = dao.insertIfAbsent(parsed.first)
        val insertedCount = insertedRows.count { it != -1L }
        return MangaSourceImportReport(
            imported = insertedCount,
            alreadyPresentCount = parsed.first.size - insertedCount,
            invalidBaseUrlCount = parsed.second,
            allDisabled = parsed.first.none { it.enabled },
            sourcePackHash = sha256(bytes)
        )
    }

    internal fun parse(bytes: ByteArray): Pair<List<SourceRecordEntity>, Int> {
        require(bytes.isNotEmpty()) { "漫画来源文件为空" }
        require(bytes.size <= MAX_BYTES) { "漫画来源文件超过 8 MiB 限制" }

        val root = json.parseToJsonElement(bytes.decodeToString())
        require(root is JsonArray) { "漫画来源文件必须是 JSON 数组" }
        require(root.size <= MAX_RECORDS) { "漫画来源数量超过 500 条限制" }

        val packHash = sha256(bytes)
        val now = System.currentTimeMillis()
        var invalidBaseUrls = 0

        val records = root.mapIndexed { index, element ->
            val obj = element as? JsonObject
                ?: throw IllegalArgumentException("第 " + (index + 1) + " 条漫画来源不是 JSON 对象")
            require(obj.string("schema") == "tsubaki-manga-source") {
                "第 " + (index + 1) + " 条来源不是椿阅原生漫画格式；不会自动转换 Legado 书源"
            }
            require(obj.string("schemaVersion") == "1") {
                "第 " + (index + 1) + " 条来源的 schemaVersion 不受支持"
            }

            val name = obj.string("name").ifBlank { "未命名漫画来源 " + (index + 1) }
            val baseUrl = obj.string("baseUrl")
            val validUrl = isHttpUrl(baseUrl)
            if (!validUrl) invalidBaseUrls++

            val raw = json.encodeToString(JsonElement.serializer(), element)
            val sourceKey = sha256(
                ("tsubaki-manga-source|" + name + "|" + baseUrl + "|" + raw).toByteArray()
            )
            SourceRecordEntity(
                id = sourceKey,
                sourceKey = sourceKey,
                name = name,
                sourceUrl = baseUrl,
                declaredType = 1,
                originalEnabled = false,
                enabled = false,
                classification = "MANGA_NATIVE_JSON",
                ruleCompatibility = when (obj.string("engine")) {
                    DumanwuNativeMangaSourceEngine.ENGINE_ID -> "DUMANWU_NATIVE_V1"
                    ShenshiNativeMangaSourceEngine.ENGINE_ID -> "SHENSHI_NATIVE_V1"
                    GoDaNativeMangaSourceEngine.ENGINE_ID -> "GODA_NATIVE_V1"
                    "copy-manga-native-v1" -> "COPY_API_NATIVE_V1"
                    "rela-manga-native-v1" -> "RELA_API_NATIVE_V1"
                    else -> "NATIVE_MANGA_CSS_V1"
                },
                verificationState = if (validUrl) {
                    SourceVerification.IMPORTED_UNVERIFIED.name
                } else {
                    "INVALID_URL"
                },
                rawJson = raw,
                sourcePackHash = packHash,
                sourceIndex = index,
                importedAtEpochMs = now
            )
        }
        return records to invalidBaseUrls
    }

    private fun readBounded(input: InputStream): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            require(total <= MAX_BYTES) { "漫画来源文件超过 8 MiB 限制" }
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

    private fun JsonObject.string(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
}

/** Keeps manga JSON exports separate from Legado book-source exports. */
object MangaSourcePackExporter {
    private val json = Json {
        prettyPrint = true
        prettyPrintIndent = "  "
    }

    fun encode(records: List<SourceRecordEntity>): ByteArray {
        val elements = records
            .filter { it.classification == "MANGA_NATIVE_JSON" }
            .sortedBy { it.sourceIndex }
            .map { record -> json.parseToJsonElement(record.rawJson) }
        return json.encodeToString(JsonArray.serializer(), JsonArray(elements)).encodeToByteArray()
    }
}
