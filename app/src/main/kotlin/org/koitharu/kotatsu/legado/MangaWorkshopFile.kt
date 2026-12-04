package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/** Portable authoring draft, never a registry backup or permission grant. */
internal object MangaWorkshopFile {
    const val MAX_BYTES = 4 * MangaWorkshopSource.MAX_JSON + 4096
    private const val FORMAT = "dropsauce-manga-workshop"
    data class Draft(val raw: String, val cdn: String)

    private fun checked(raw: String, cdn: String): Draft {
        val source = MangaWorkshopSource.parse(raw)
        require(source.base.host != "example.invalid" && !source.base.host.endsWith(".example.invalid"))
        require(cdn.length <= 512)
        val origin = MangaWorkshopSource.cdnOrigin(cdn)
        require(origin == null || (origin.username.isEmpty() && origin.password.isEmpty()))
        return Draft(raw, origin?.toString().orEmpty())
    }

    fun encode(raw: String, cdn: String): String {
        val draft = checked(raw, cdn)
        val payload = JsonObject(mapOf(
            "format" to JsonPrimitive(FORMAT),
            "schemaVersion" to JsonPrimitive(1),
            "source" to Json.parseToJsonElement(draft.raw),
            "cdn" to JsonPrimitive(draft.cdn),
        )).toString()
        require(payload.toByteArray(Charsets.UTF_8).size <= MAX_BYTES)
        return payload
    }

    fun decode(raw: String): Draft {
        require(raw.length in 1..MAX_BYTES)
        require(raw.toByteArray(Charsets.UTF_8).size <= MAX_BYTES)
        val root = Json.parseToJsonElement(raw.removePrefix("\uFEFF")) as? JsonObject
            ?: error("Expected manga draft object")
        if ("format" !in root) return checked(root.toString(), "")
        require(root.keys == setOf("format", "schemaVersion", "source", "cdn"))
        require(root["format"] == JsonPrimitive(FORMAT) && root["schemaVersion"] == JsonPrimitive(1))
        val source = root["source"] as? JsonObject ?: error("Expected manga source")
        val cdn = root["cdn"] as? JsonPrimitive ?: error("Expected CDN string")
        require(cdn.isString)
        return checked(source.toString(), cdn.content)
    }

    fun read(input: InputStream): Draft {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            require(output.size() <= MAX_BYTES - n)
            output.write(buffer, 0, n)
        }
        val raw = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(output.toByteArray())).toString()
        return decode(raw)
    }
}
