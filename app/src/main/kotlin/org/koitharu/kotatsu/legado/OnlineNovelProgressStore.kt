package org.koitharu.kotatsu.legado

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.security.MessageDigest

/**
 * Local, app-private progress for explicitly opened online books.
 * Stores no cookies, headers, source scripts or chapter body.
 * Call after a successful navigation/scroll checkpoint; never on prefetch.
 */
internal class OnlineNovelProgressStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        "legado_online_novel_progress_v1", Context.MODE_PRIVATE,
    )

    data class Record(val position: OnlineNovelSession.Position, val updatedAt: Long?)

    suspend fun load(sourceUrl: String, bookUrl: String): OnlineNovelSession.Position? =
        loadRecord(sourceUrl, bookUrl)?.position

    suspend fun loadRecord(sourceUrl: String, bookUrl: String): Record? =
        withContext(Dispatchers.IO) {
            val key = key(sourceUrl, bookUrl)
            synchronized(guard) {
                runCatching {
                    val raw = prefs.getString(key, null) ?: return@synchronized null
                    if (raw.length > MAX_RECORD_CHARS) return@synchronized null
                    val json = JSONObject(raw)
                    val url = json.getString("chapter")
                    val offset = json.getInt("offset")
                    if (url.isBlank() || url.length > MAX_URL_CHARS || offset < 0) null
                    else Record(OnlineNovelSession.Position(url, offset, json.optInt("block", -1).takeIf { it in 0..2_000_000 }),
                        json.optLong("updated", 0).takeIf { it > 0 })
                }.getOrNull()
            }
        }

    suspend fun save(sourceUrl: String, bookUrl: String, position: OnlineNovelSession.Position): Boolean =
        withContext(Dispatchers.IO) {
            require(position.chapterUrl.isNotBlank() && position.chapterUrl.length <= MAX_URL_CHARS)
            require(position.characterOffset >= 0)
            val key = key(sourceUrl, bookUrl)
            val record = JSONObject()
                .put("chapter", position.chapterUrl)
                .put("offset", position.characterOffset)
                .put("block", position.blockIndex ?: -1)
                .put("updated", System.currentTimeMillis())
                .toString()
            require(record.length <= MAX_RECORD_CHARS)
            synchronized(guard) {
                val editor = prefs.edit().putString(key, record)
                val older = prefs.all.entries.filter { it.key != key }.sortedBy { entry ->
                    runCatching { JSONObject(entry.value as String).optLong("updated", 0) }.getOrDefault(0)
                }
                older.take((older.size + 1 - MAX_BOOKS).coerceAtLeast(0))
                    .forEach { editor.remove(it.key) }
                editor.commit()
            }
        }

    /** Preserve all existing checkpoints, including invalid records; no eviction during restore. */
    suspend fun restoreMissing(sourceUrl: String, bookUrl: String, record: Record): Boolean =
        withContext(Dispatchers.IO) {
            val position = record.position
            require(position.chapterUrl.length in 1..MAX_URL_CHARS)
            require(position.characterOffset in 0..2_000_000)
            require(position.blockIndex == null || position.blockIndex in 0..2_000_000)
            val key = key(sourceUrl, bookUrl)
            val raw = JSONObject().put("chapter", position.chapterUrl)
                .put("offset", position.characterOffset).put("block", position.blockIndex ?: -1)
                .put("updated", record.updatedAt ?: 0L).toString()
            require(raw.length <= MAX_RECORD_CHARS)
            synchronized(guard) {
                if (prefs.contains(key)) return@synchronized false
                require(prefs.all.size < MAX_BOOKS)
                check(prefs.edit().putString(key, raw).commit()) { "Cannot restore checkpoint" }
                true
            }
        }

    suspend fun remove(sourceUrl: String, bookUrl: String): Boolean = withContext(Dispatchers.IO) {
        val key = key(sourceUrl, bookUrl)
        synchronized(guard) { prefs.edit().remove(key).commit() }
    }

    private fun key(sourceUrl: String, bookUrl: String): String {
        require(sourceUrl.isNotBlank() && bookUrl.isNotBlank())
        require(sourceUrl.length <= MAX_URL_CHARS && bookUrl.length <= MAX_URL_CHARS)
        val digest = MessageDigest.getInstance("SHA-256")
        // Length-prefix the source so the two inputs cannot collide by concatenation.
        val source = sourceUrl.toByteArray(Charsets.UTF_8)
        digest.update(source.size.toString().toByteArray(Charsets.US_ASCII))
        digest.update(0.toByte())
        digest.update(source)
        digest.update(bookUrl.toByteArray(Charsets.UTF_8))
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    }

    companion object {
        private val guard = Any()
        private const val MAX_BOOKS = 100
        private const val MAX_URL_CHARS = 8192
        private const val MAX_RECORD_CHARS = 65536
    }
}
