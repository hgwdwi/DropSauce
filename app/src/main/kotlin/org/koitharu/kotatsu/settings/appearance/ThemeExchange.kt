package org.koitharu.kotatsu.settings.appearance

import java.io.InputStream
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A single data-only portable theme; no images, paths, executable data or network access. */
@Serializable
private data class ThemeEnvelope(val format: String, val version: Int, val theme: SavedAppearance)

internal object ThemeExchange {
    const val MAX_BYTES = 32 * 1024
    private const val FORMAT = "tsubaki-appearance"
    private const val VERSION = 1
    private val json = Json { prettyPrint = true; encodeDefaults = true }

    fun encode(theme: SavedAppearance): ByteArray {
        require(theme.validated())
        return json.encodeToString(ThemeEnvelope.serializer(), ThemeEnvelope(FORMAT, VERSION, theme))
            .toByteArray(Charsets.UTF_8).also { require(it.size <= MAX_BYTES) }
    }

    fun decode(bytes: ByteArray): SavedAppearance {
        require(bytes.isNotEmpty() && bytes.size <= MAX_BYTES)
        val envelope = json.decodeFromString(ThemeEnvelope.serializer(),
            bytes.decodeToString(throwOnInvalidSequence = true))
        require(envelope.format == FORMAT && envelope.version == VERSION)
        require(envelope.theme.validated())
        return envelope.theme
    }

    fun read(input: InputStream): SavedAppearance {
        val buffer = ByteArray(MAX_BYTES + 1)
        var count = 0
        while (count < buffer.size) {
            val n = input.read(buffer, count, buffer.size - count)
            if (n < 0) break
            if (n == 0) {
                val one = input.read()
                if (one < 0) break
                buffer[count++] = one.toByte()
            } else count += n
        }
        require(count <= MAX_BYTES)
        return decode(buffer.copyOf(count))
    }
}
