package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Private file-backed source registry. Import inspection has no side effects.
 * Unsupported entries may be retained for later adapter work, but are forced disabled.
 */
internal class LegadoSourceStore(private val directory: File) {

    data class BatchSaveResult(
        val saved: Int,
        val disabled: Int,
        val duplicatesSkipped: Int,
    )

    data class SeedResult(
        val added: Int,
        val alreadyPresent: Int,
        val disabled: Int,
        val total: Int,
    )

    private val registry = File(directory, "legado-sources.json")
    private val bundledSeedMarker = File(directory, "legado-source-pack-v1.imported")

    fun list(): List<LegadoSourcePreflight.Inspection> = synchronized(guard) {
        if (!registry.exists()) return@synchronized emptyList()
        if (registry.length() > MAX_BYTES) throw IOException("Source registry exceeds size limit")
        val data = registry.readText(Charsets.UTF_8)
        if (data == "[]") return@synchronized emptyList()
        // A stricter parser after an app upgrade can invalidate previously enabled sources.
        // Present them disabled immediately; persist the normalized state on the next write.
        LegadoSourcePreflight.inspect(data).map(::safeForStorage)
    }

    /**
     * Merge the packaged user-provided source pack once. Existing user edits always win.
     * Unsupported entries are retained disabled; no source JavaScript is evaluated.
     */
    fun seedBundledOnce(input: String): SeedResult? = synchronized(guard) {
        if (bundledSeedMarker.exists()) return@synchronized null
        val candidates = LegadoSourcePreflight.inspect(input)
        require(candidates.size <= MAX_SOURCES) { "Too many bundled sources" }

        val merged = list().associateBy { it.url }.toMutableMap()
        val additions = LinkedHashMap<String, LegadoSourcePreflight.Inspection>()
        var alreadyPresent = 0
        for (candidate in candidates) {
            val validated = LegadoSourcePreflight.inspect(candidate.original.toString()).single()
            if (validated.url in merged || validated.url in additions) {
                alreadyPresent++
            } else {
                additions[validated.url] = safeForStorage(validated)
            }
        }
        require(merged.size + additions.size <= MAX_SOURCES) { "Source registry exceeds count limit" }
        merged.putAll(additions)
        write(merged.values.toList())

        // Write the marker only after the registry replacement succeeds. If marker creation
        // fails, the next launch safely retries and skips every URL already present.
        bundledSeedMarker.writeText("v1\n", Charsets.UTF_8)
        SeedResult(
            added = additions.size,
            alreadyPresent = alreadyPresent,
            disabled = additions.values.count { !it.enabled || !it.supportedSubset },
            total = merged.size,
        )
    }

    /** Workshop creation must never overwrite an existing source, even on a concurrent import. */
    fun createFromWorkshop(raw: String) = synchronized(guard) {
        val validated = SourceWorkshop.validate(raw)
        require(SourceWorkshop.canSave(validated)) { "Replace the template host first" }
        val existing = list()
        val target = LegadoUrl.parse(validated.url)
        require(existing.none { runCatching { LegadoUrl.parse(it.url) == target }.getOrDefault(false) }) {
            "Source already exists"
        }
        write(existing + validated)
    }

    /** Save only a source that the current reader can execute. */
    fun save(source: LegadoSourcePreflight.Inspection) = synchronized(guard) {
        val validated = LegadoSourcePreflight.inspect(source.original.toString()).single()
        require(validated.supportedSubset) { "Unsupported source" }
        val existing = list().filterNot { it.url == validated.url }
        write(existing + validated)
    }

    /**
     * Preserve a reviewed source even when its rule subset is not implemented.
     * Unsupported sources are stored disabled and cannot enter search execution paths.
     */
    fun saveForLater(source: LegadoSourcePreflight.Inspection) = synchronized(guard) {
        val validated = LegadoSourcePreflight.inspect(source.original.toString()).single()
        val stored = safeForStorage(validated)
        val existing = list().filterNot { it.url == stored.url }
        write(existing + stored)
    }

    /** Save an entire reviewed import in one atomic registry replacement. */
    fun saveAll(sources: List<LegadoSourcePreflight.Inspection>): BatchSaveResult = synchronized(guard) {
        require(sources.isNotEmpty() && sources.size <= MAX_SOURCES) { "Invalid source count" }
        val unique = LinkedHashMap<String, LegadoSourcePreflight.Inspection>()
        var duplicatesSkipped = 0
        for (candidate in sources) {
            val validated = LegadoSourcePreflight.inspect(candidate.original.toString()).single()
            if (unique.containsKey(validated.url)) {
                duplicatesSkipped++
            } else {
                unique[validated.url] = safeForStorage(validated)
            }
        }
        val existing = list().associateBy { it.url }.toMutableMap()
        unique.forEach { (url, candidate) -> existing[url] = candidate }
        write(existing.values.toList())
        BatchSaveResult(
            saved = unique.size,
            disabled = unique.values.count { !it.supportedSubset },
            duplicatesSkipped = duplicatesSkipped,
        )
    }

    private fun safeForStorage(source: LegadoSourcePreflight.Inspection): LegadoSourcePreflight.Inspection {
        if (source.supportedSubset || !source.enabled) return source
        val disabled = JsonObject(source.original.toMutableMap().apply {
            put("enabled", JsonPrimitive(false))
        })
        // Preserve whole-registry diagnostics (including duplicate URLs) when normalizing.
        return source.copy(enabled = false, original = disabled)
    }

    fun remove(url: String): Boolean = synchronized(guard) {
        val existing = list()
        val remaining = existing.filterNot { it.url == url }
        if (remaining.size == existing.size) return@synchronized false
        write(remaining)
        true
    }

    /** Delete only the reviewed configuration; a later edit invalidates confirmation. */
    fun removeIfUnchanged(source: LegadoSourcePreflight.Inspection): Boolean = synchronized(guard) {
        val existing = list()
        if (!existing.contains(source)) return@synchronized false
        write(existing.filterNot { it == source })
        true
    }

    private fun write(sources: List<LegadoSourcePreflight.Inspection>) {
        val data = JsonArray(sources.map { it.original }).toString()
        val bytes = data.toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_BYTES)
        // Re-inspect the complete registry. Unsupported or duplicate entries must be disabled.
        if (sources.isNotEmpty()) {
            val checked = LegadoSourcePreflight.inspect(data)
            require(checked.all { it.supportedSubset || !it.enabled }) {
                "Unsupported sources must remain disabled"
            }
        }
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Cannot create source directory")
        val stage = File.createTempFile("legado-", ".tmp", directory)
        try {
            stage.outputStream().use { out ->
                out.write(bytes)
                out.fd.sync()
            }
            Files.move(stage.toPath(), registry.toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            stage.delete()
        }
    }

    companion object {
        private val guard = Any()
        private const val MAX_BYTES = 4 * 1024 * 1024
        private const val MAX_SOURCES = 2000
    }
}
