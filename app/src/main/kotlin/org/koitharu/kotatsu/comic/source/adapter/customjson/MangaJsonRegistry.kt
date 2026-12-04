package org.koitharu.kotatsu.comic.source.adapter.customjson

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/** Local-only JSON comic registry, independent of the existing CSS and novel registries. */
internal class MangaJsonRegistry(private val directory: File) {
    @Serializable
    data class Entry(val id: String, val raw: String, val enabled: Boolean = false) {
        fun config() = MangaJsonConfig.parse(raw)
        val sourceId: String get() = "custom-json:$id"
    }

    @Serializable
    private data class State(val version: Int = 1, val entries: List<Entry> = emptyList())

    private val file = File(directory, "manga-json-v1.json")

    fun list(): List<Entry> = synchronized(guard) { read().entries }

    fun create(raw: String): Entry = synchronized(guard) {
        val config = MangaJsonConfig.parse(raw)
        val state = read()
        require(state.entries.size < MAX_ENTRIES)
        require(state.entries.none { it.config().endpoint() == config.endpoint() &&
            it.config().searchParameter == config.searchParameter }) { "Duplicate JSON comic endpoint" }
        val entry = Entry(UUID.randomUUID().toString(), raw)
        write(state.copy(entries = state.entries + entry))
        entry
    }

    fun setEnabled(expected: Entry, enabled: Boolean): Entry = synchronized(guard) {
        val state = read()
        require(expected in state.entries) { "JSON comic source changed" }
        val updated = expected.copy(enabled = enabled)
        write(state.copy(entries = state.entries.map { if (it == expected) updated else it }))
        updated
    }

    fun remove(expected: Entry) = synchronized(guard) {
        val state = read()
        require(expected in state.entries) { "JSON comic source changed" }
        write(state.copy(entries = state.entries.filterNot { it == expected }))
    }

    fun requireEnabled(expected: Entry) = synchronized(guard) {
        require(expected.enabled && expected in read().entries) { "JSON comic source disabled or changed" }
    }

    /** Explicit factory for later UI integration. Does not register or start requests. */
    fun adapter(entry: Entry, allowed: () -> Boolean): MangaJsonAdapter {
        val config = entry.config()
        return MangaJsonAdapter(
            sourceId = entry.sourceId,
            name = config.name,
            base = config.base(),
            searchEndpoint = config.endpoint(),
            searchParameter = config.searchParameter,
            searchRules = config.search.rules(),
            chapterRules = config.chapters.rules(),
            pageRules = config.pages.rules(),
            cdn = config.imageCdn(),
            enabled = entry.enabled,
            ensureSourceEnabled = { withContext(Dispatchers.IO) { requireEnabled(entry) } },
            allowed = allowed,
        )
    }

    private fun read(): State {
        if (!file.exists()) return State()
        require(file.length() in 1..MAX_BYTES.toLong())
        val state = Json.decodeFromString(State.serializer(), file.readText(Charsets.UTF_8))
        require(state.version == 1 && state.entries.size <= MAX_ENTRIES)
        require(state.entries.map { it.id }.distinct().size == state.entries.size)
        val identities = state.entries.map {
            require(UUID.fromString(it.id).toString() == it.id)
            val config = it.config()
            config.endpoint() to config.searchParameter
        }
        require(identities.distinct().size == identities.size)
        return state
    }

    private fun write(state: State) {
        val bytes = Json.encodeToString(State.serializer(), state).toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_BYTES)
        require(directory.isDirectory || directory.mkdirs())
        val temp = File.createTempFile("manga-json-", ".tmp", directory)
        try {
            temp.outputStream().use { it.write(bytes); it.fd.sync() }
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temp.delete()
        }
    }

    private companion object {
        val guard = Any()
        const val MAX_ENTRIES = 50
        const val MAX_BYTES = 2 * 1024 * 1024
    }
}
