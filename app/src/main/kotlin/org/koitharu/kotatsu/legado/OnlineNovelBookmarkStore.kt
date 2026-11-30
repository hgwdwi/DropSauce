package org.koitharu.kotatsu.legado

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID

/** App-private explicit bookmarks; independent of progress and disposable caches. IO only. */
internal class OnlineNovelBookmarkStore(directory: File) {
    private val registry = File(directory, "online-bookmarks-v1.json")

    @Serializable
    data class Bookmark(
        val id: String,
        val bookKey: String,
        val chapterUrl: String,
        val chapterTitle: String,
        val offset: Int,
        val block: Int?,
        val createdAt: Long,
    ) {
        fun position() = OnlineNovelSession.Position(chapterUrl, offset, block)
    }

    @Serializable
    private data class Registry(val version: Int = 1, val entries: List<Bookmark>)

    fun list(key: String): List<Bookmark> = synchronized(guard) {
        require(HASH.matches(key))
        read().filter { it.bookKey == key }.sortedByDescending { it.createdAt }
    }

    fun add(key: String, title: String, position: OnlineNovelSession.Position): Bookmark = synchronized(guard) {
        require(HASH.matches(key))
        val entries = read()
        entries.firstOrNull { it.bookKey == key && it.position() == position }?.let { return@synchronized it }
        require(entries.size < MAX_TOTAL && entries.count { it.bookKey == key } < MAX_PER_BOOK)
        val item = Bookmark(UUID.randomUUID().toString(), key, position.chapterUrl,
            title.take(512), position.characterOffset, position.blockIndex, System.currentTimeMillis())
        validate(item)
        write(entries + item)
        item
    }

    /** Validate all incoming records before one atomic merge; existing IDs and positions win. */
    fun restoreMissing(key: String, incoming: List<Bookmark>) = synchronized(guard) {
        require(HASH.matches(key) && incoming.size <= MAX_PER_BOOK)
        incoming.forEach { require(it.bookKey == key); validate(it) }
        val entries = read()
        val merged = entries.toMutableList()
        for (item in incoming) {
            if (merged.any { it.id == item.id || (it.bookKey == key && it.position() == item.position()) }) continue
            require(merged.size < MAX_TOTAL && merged.count { it.bookKey == key } < MAX_PER_BOOK)
            merged.add(item)
        }
        if (merged != entries) write(merged)
    }

    fun remove(key: String, id: String): Boolean = synchronized(guard) {
        require(HASH.matches(key))
        val entries = read()
        val next = entries.filterNot { it.bookKey == key && it.id == id }
        if (next.size == entries.size) false else {
            write(next)
            true
        }
    }

    private fun validate(item: Bookmark) {
        require(HASH.matches(item.bookKey) && ID.matches(item.id))
        require(item.chapterUrl.length in 1..8192 && item.chapterTitle.length <= 512)
        require(item.offset in 0..2_000_000 && (item.block == null || item.block in 0..2_000_000))
        require(item.createdAt >= 0)
    }

    private fun read(): List<Bookmark> {
        if (!registry.exists()) return emptyList()
        require(registry.length() in 1..MAX_BYTES.toLong())
        val bytes = registry.inputStream().use { input ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                require(output.size() <= MAX_BYTES - count)
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
        val value = Json.decodeFromString<Registry>(
            Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString())
        require(value.version == 1 && value.entries.size <= MAX_TOTAL)
        value.entries.forEach(::validate)
        require(value.entries.distinctBy { it.id }.size == value.entries.size)
        require(value.entries.groupingBy { it.bookKey }.eachCount().values.all { it <= MAX_PER_BOOK })
        return value.entries
    }

    private fun write(entries: List<Bookmark>) {
        val data = Json.encodeToString(Registry(entries = entries)).toByteArray(Charsets.UTF_8)
        require(data.size <= MAX_BYTES)
        val parent = requireNotNull(registry.parentFile)
        require(parent.isDirectory || parent.mkdirs())
        val stage = File.createTempFile("online-bookmarks-", ".tmp", parent)
        try {
            stage.outputStream().use { it.write(data); it.fd.sync() }
            Files.move(stage.toPath(), registry.toPath(), StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING)
        } finally {
            stage.delete()
        }
    }

    companion object {
        const val MAX_PER_BOOK = 100
        private const val MAX_TOTAL = 1000
        private const val MAX_BYTES = 2 * 1024 * 1024
        private val guard = Any()
        private val HASH = Regex("[0-9a-f]{64}")
        private val ID = Regex("[0-9a-f-]{36}")

        fun key(sourceUrl: String, bookUrl: String, fingerprint: String): String {
            require(sourceUrl.length in 1..8192 && bookUrl.length in 1..8192 && HASH.matches(fingerprint))
            val digest = MessageDigest.getInstance("SHA-256")
            for (part in listOf(sourceUrl, bookUrl, fingerprint)) {
                val bytes = part.toByteArray(Charsets.UTF_8)
                digest.update(bytes.size.toString().toByteArray(Charsets.US_ASCII))
                digest.update(0.toByte())
                digest.update(bytes)
            }
            return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
        }
    }
}
