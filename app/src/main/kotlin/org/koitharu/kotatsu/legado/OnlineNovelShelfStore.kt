package org.koitharu.kotatsu.legado

import kotlinx.serialization.Serializable
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * Durable explicit online favorites, independent of disposable chapter caches.
 * All disk calls must run on an IO dispatcher. Never persist rule variables,
 * cookies, headers, source JSON or chapter bodies. URLs may contain sensitive
 * query values; keep this registry app-private. Explicit portable backup filters URLs separately.
 */
internal class OnlineNovelShelfStore(directory: File) {
    private val registry = File(directory, "online-shelf-v1.json")

    @Serializable
    data class Entry(
        val sourceUrl: String,
        val sourceFingerprint: String,
        val bookUrl: String,
        val title: String,
        val author: String? = null,
        val addedAt: Long,
        val group: String? = null,
        @OptIn(ExperimentalSerializationApi::class)
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val labels: List<String> = emptyList(),
    ) {
        fun seed() = LegadoCssReader.Book(title, bookUrl, author)
    }

    @Serializable
    private data class Registry(val version: Int = 1, val entries: List<Entry>)

    fun list(): List<Entry> = synchronized(guard) { read() }

    /** Restore only missing entries; never replace an existing edition or its group. */
    fun restoreMissing(entry: Entry): Entry = synchronized(guard) {
        validate(entry)
        val entries = read()
        val existing = entries.firstOrNull { it.sourceUrl == entry.sourceUrl && it.bookUrl == entry.bookUrl }
        if (existing != null) return@synchronized existing
        require(entries.size < MAX_BOOKS)
        write(entries + entry)
        entry
    }

    fun contains(sourceUrl: String, bookUrl: String): Boolean = synchronized(guard) {
        read().any { it.sourceUrl == sourceUrl && it.bookUrl == bookUrl }
    }

    /**
     * Only a self-contained original search seed can be reconstructed safely.
     * A refreshed source configuration requires explicit re-adding the book.
     */
    fun save(source: LegadoSourcePreflight.Inspection, seed: LegadoCssReader.Book): Entry =
        synchronized(guard) {
            require(source.enabled && source.supportedSubset) { "Unsupported or disabled source" }
            require(seed.variables.isEmpty()) { "Book requires transient search variables" }
            val entries = read()
            val previous = entries.firstOrNull { it.sourceUrl == source.url && it.bookUrl == seed.url }
            val entry = Entry(source.url, fingerprint(source), seed.url, seed.title.take(MAX_TITLE),
                seed.author?.take(MAX_TITLE), previous?.addedAt ?: System.currentTimeMillis(), previous?.group, previous?.labels.orEmpty())
            validate(entry)
            val updated = entries.filterNot { it.sourceUrl == entry.sourceUrl && it.bookUrl == entry.bookUrl } + entry
            require(updated.size <= MAX_BOOKS) { "Online shelf is full" }
            write(updated)
            entry
        }

    /** Add a confirmed alternate without deleting the old entry or touching either checkpoint. */
    fun addAlternate(original: Entry, source: LegadoSourcePreflight.Inspection,
                     seed: LegadoCssReader.Book): Entry = synchronized(guard) {
        require(source.enabled && source.supportedSubset && seed.variables.isEmpty())
        require(source.url != original.sourceUrl || seed.url != original.bookUrl)
        val entries = read()
        check(entries.contains(original)) { "Original shelf entry changed" }
        val existing = entries.firstOrNull { it.sourceUrl == source.url && it.bookUrl == seed.url }
        if (existing != null) {
            check(existing.sourceFingerprint == fingerprint(source)) { "Alternate source changed" }
            return@synchronized existing
        }
        val alternate = Entry(source.url, fingerprint(source), seed.url, seed.title.take(MAX_TITLE),
            seed.author?.take(MAX_TITLE), System.currentTimeMillis(), original.group, original.labels)
        validate(alternate)
        require(entries.size < MAX_BOOKS) { "Online shelf is full" }
        write(entries + alternate)
        alternate
    }

    /** Confirmed removal only applies to the exact entry that was presented to the user. */
    fun removeIfUnchanged(entry: Entry): Boolean = synchronized(guard) {
        val entries = read()
        if (!entries.contains(entry)) return@synchronized false
        write(entries.filterNot { it == entry })
        true
    }

    fun remove(sourceUrl: String, bookUrl: String): Boolean = synchronized(guard) {
        val entries = read()
        val remaining = entries.filterNot { it.sourceUrl == sourceUrl && it.bookUrl == bookUrl }
        if (remaining.size == entries.size) false else {
            write(remaining)
            true
        }
    }

    /** Empty group means ungrouped. Preserve group on source refresh. */
    fun setGroup(sourceUrl: String, bookUrl: String, group: String?): Boolean = synchronized(guard) {
        val normalized = group?.trim()?.takeIf { it.isNotEmpty() }
        require(normalized == null || (normalized.length <= MAX_GROUP && normalized.none { it.isISOControl() })) {
            "Invalid group"
        }
        val entries = read()
        val existing = entries.firstOrNull { it.sourceUrl == sourceUrl && it.bookUrl == bookUrl }
            ?: return@synchronized false
        if (existing.group != normalized) {
            val updated = existing.copy(group = normalized)
            validate(updated)
            write(entries.map { if (it == existing) updated else it })
        }
        true
    }

    /** All-or-nothing mutation of explicitly selected, unchanged entries. */
    fun removeBatch(selected: Set<Entry>): Boolean = synchronized(guard) {
        require(selected.size in 1..MAX_BOOKS)
        val entries = read()
        if (!entries.containsAll(selected)) return@synchronized false
        write(entries.filterNot { it in selected })
        true
    }

    fun setGroupBatch(selected: Set<Entry>, group: String?): Boolean = synchronized(guard) {
        require(selected.size in 1..MAX_BOOKS)
        val normalized = group?.trim()?.takeIf { it.isNotEmpty() }
        require(normalized == null || (normalized.length <= MAX_GROUP && normalized.none { it.isISOControl() }))
        val entries = read()
        if (!entries.containsAll(selected)) return@synchronized false
        val updated = entries.map { if (it in selected) it.copy(group = normalized) else it }
        updated.forEach(::validate)
        if (updated != entries) write(updated)
        true
    }

    /** All selected snapshots must still match; validate every result before the atomic write. */
    fun editLabelBatch(selected: Set<Entry>, raw: String, add: Boolean): Boolean = synchronized(guard) {
        require(selected.size in 1..MAX_BOOKS)
        val label = OnlineShelfLabels.normalize(raw)
        val entries = read()
        if (!entries.containsAll(selected)) return@synchronized false
        val updated = entries.map {
            if (it in selected) it.copy(labels = OnlineShelfLabels.edit(it.labels, label, add)) else it
        }
        updated.forEach(::validate)
        if (updated != entries) write(updated)
        true
    }

    /** Global label rename/merge, conditional on the exact confirmed affected set. */
    fun renameLabel(from: String, to: String, expected: Set<Entry>, targetExists: Boolean): Boolean = synchronized(guard) {
        val old = OnlineShelfLabels.normalize(from)
        val target = OnlineShelfLabels.normalize(to)
        require(old != target && expected.isNotEmpty())
        val entries = read()
        val affected = entries.filter { old in it.labels }.toSet()
        if (affected != expected || entries.any { target in it.labels } != targetExists) return@synchronized false
        val updated = entries.map {
            if (it in affected) it.copy(labels = OnlineShelfLabels.rename(it.labels, old, target)) else it
        }
        updated.forEach(::validate)
        write(updated)
        true
    }

    /** Missing, disabled or changed sources must not be used for a request. */
    fun resolve(entry: Entry, sources: List<LegadoSourcePreflight.Inspection>): LegadoSourcePreflight.Inspection? =
        sources.firstOrNull {
            it.url == entry.sourceUrl && it.enabled && it.supportedSubset &&
                fingerprint(it) == entry.sourceFingerprint
        }

    /** Resolve a single local snapshot; never use this index to authorize a later network open. */
    fun resolveSnapshot(entries: List<Entry>, sources: List<LegadoSourcePreflight.Inspection>):
        List<LegadoSourcePreflight.Inspection?> {
        val eligible = sources.filter { it.enabled && it.supportedSubset }.groupBy { it.url }
        val fingerprints = HashMap<String, Map<String, LegadoSourcePreflight.Inspection>>()
        return entries.map { entry ->
            val byFingerprint = fingerprints.getOrPut(entry.sourceUrl) {
                buildMap {
                    for (source in eligible[entry.sourceUrl].orEmpty()) {
                        val key = fingerprint(source)
                        if (!containsKey(key)) put(key, source)
                    }
                }
            }
            byFingerprint[entry.sourceFingerprint]
        }
    }

    private fun read(): List<Entry> {
        if (!registry.exists()) return emptyList()
        if (registry.length() !in 1..MAX_BYTES.toLong()) throw IOException("Invalid online shelf size")
        val data = registry.inputStream().use { input ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (output.size() > MAX_BYTES - count) throw IOException("Online shelf exceeds size limit")
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
        val text = Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(data)).toString()
        val parsed = Json.decodeFromString<Registry>(text)
        require(parsed.version == 1 && parsed.entries.size <= MAX_BOOKS) { "Unsupported online shelf" }
        parsed.entries.forEach(::validate)
        require(parsed.entries.distinctBy { it.sourceUrl to it.bookUrl }.size == parsed.entries.size) {
            "Duplicate online shelf entry"
        }
        return parsed.entries.sortedByDescending { it.addedAt }
    }

    private fun write(entries: List<Entry>) {
        val bytes = Json.encodeToString(Registry(entries = entries)).toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_BYTES) { "Online shelf exceeds size limit" }
        val directory = requireNotNull(registry.parentFile)
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Cannot create online shelf")
        val stage = File.createTempFile("online-shelf-", ".tmp", directory)
        try {
            stage.outputStream().use {
                it.write(bytes)
                it.fd.sync()
            }
            Files.move(stage.toPath(), registry.toPath(), StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING)
        } finally {
            stage.delete()
        }
    }

    private fun validate(entry: Entry) {
        require(entry.sourceUrl.length in 1..8192 && entry.bookUrl.length in 1..8192)
        require(entry.title.isNotBlank() && entry.title.length <= MAX_TITLE)
        require((entry.author?.length ?: 0) <= MAX_TITLE)
        require(entry.group == null || (entry.group.isNotBlank() && entry.group == entry.group.trim() &&
            entry.group.length <= MAX_GROUP && entry.group.none { it.isISOControl() }))
        OnlineShelfLabels.validate(entry.labels)
        require(entry.addedAt >= 0 && FINGERPRINT.matches(entry.sourceFingerprint))
        require(LegadoRedirectPolicy.isSameOrigin(LegadoUrl.parse(entry.sourceUrl),
            LegadoUrl.parse(entry.bookUrl))) { "Cross-origin shelf entry" }
    }

    companion object {
        private val guard = Any()
        private val FINGERPRINT = Regex("[0-9a-f]{64}")
        const val MAX_GROUP = 40
        private const val MAX_TITLE = 512
        private const val MAX_BOOKS = 200
        private const val MAX_BYTES = 2 * 1024 * 1024

        fun fingerprint(source: LegadoSourcePreflight.Inspection): String =
            MessageDigest.getInstance("SHA-256").digest(source.original.toString().toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it.toInt() and 255) }
    }
}
