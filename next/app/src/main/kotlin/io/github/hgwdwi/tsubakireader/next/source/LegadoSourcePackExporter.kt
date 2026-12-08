package io.github.hgwdwi.tsubakireader.next.source

import io.github.hgwdwi.tsubakireader.next.data.SourceRecordEntity
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement

/**
 * Exports the original source definitions without re-serializing them into a lossy DTO.
 * Unknown Legado fields and nested rule objects are retained as JsonElement values.
 */
object LegadoSourcePackExporter {
    private val json = Json {
        prettyPrint = true
        prettyPrintIndent = "  "
    }

    fun encode(records: List<SourceRecordEntity>): ByteArray {
        val elements = records
            .sortedBy { it.sourceIndex }
            .map { record ->
                json.parseToJsonElement(record.rawJson)
            }
        return json.encodeToString(JsonArray.serializer(), JsonArray(elements)).encodeToByteArray()
    }
}
