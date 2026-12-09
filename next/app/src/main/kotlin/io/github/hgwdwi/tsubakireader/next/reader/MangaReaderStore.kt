package io.github.hgwdwi.tsubakireader.next.reader

import android.content.Context
import android.graphics.Bitmap
import io.github.hgwdwi.tsubakireader.next.source.MangaImageDecoder
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

class MangaReaderStore(context: Context) {
    private val app = context.applicationContext
    private val directory = File(app.cacheDir, "manga-reader-v1")
    private val prefs = app.getSharedPreferences("manga-reader-progress-v1", Context.MODE_PRIVATE)
    fun mode(): MangaReadingMode = runCatching {
        MangaReadingMode.valueOf(prefs.getString("mode", MangaReadingMode.VERTICAL.name).orEmpty())
    }.getOrDefault(MangaReadingMode.VERTICAL)
    fun saveMode(mode: MangaReadingMode) { prefs.edit().putString("mode", mode.name).apply() }
    fun restore(session: MangaReaderSession) =
        restorePage(prefs.getInt("page:" + session.progressKey, 0), session.pages.size)
    fun save(session: MangaReaderSession, position: Int) {
        prefs.edit().putInt("page:" + session.progressKey, restorePage(position, session.pages.size)).apply()
    }

    suspend fun image(session: MangaReaderSession, position: Int, refresh: Boolean = false): Bitmap =
        withContext(Dispatchers.IO) {
            LOCK.withLock {
                val key = session.cacheKey(position)
                check(directory.isDirectory || directory.mkdirs()) { "无法创建漫画缓存目录" }
                val target = File(directory, "$key.img")
                if (refresh) target.delete()
                if (target.isFile) {
                    val cached = runCatching {
                        require(target.length() in 1..MAX_IMAGE_BYTES.toLong())
                        MangaImageDecoder.decode(target.readBytes())
                    }.getOrNull()
                    if (cached != null) {
                        target.setLastModified(System.currentTimeMillis())
                        return@withLock cached
                    }
                    target.delete()
                }
                coroutineContext.ensureActive()
                val bytes = session.engine.fetchImage(session.source, session.pages[position])
                coroutineContext.ensureActive()
                require(bytes.size in 1..MAX_IMAGE_BYTES) { "图片大小无效" }
                val bitmap = MangaImageDecoder.decode(bytes)
                try {
                    // Cache failure must not prevent reading an otherwise valid image.
                    runCatching {
                        val temp = File(directory, "$key.part")
                        try {
                            temp.writeBytes(bytes)
                            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING,
                                StandardCopyOption.ATOMIC_MOVE)
                            target.setLastModified(System.currentTimeMillis())
                            prune()
                        } finally { temp.delete() }
                    }
                    coroutineContext.ensureActive()
                    bitmap
                } catch (e: Throwable) {
                    bitmap.recycle()
                    throw e
                }
            }
        }

    suspend fun prefetch(session: MangaReaderSession, position: Int) {
        for (next in prefetchPositions(position, session.pages.size)) {
            coroutineContext.ensureActive()
            // Keep only encoded files, not decoded bitmaps, for off-screen prefetch.
            try { image(session, next).recycle() }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { /* visible page provides its own retry */ }
        }
    }

    suspend fun clearCache() = withContext(Dispatchers.IO) {
        LOCK.withLock { directory.listFiles()?.forEach { it.delete() }; Unit }
    }

    private fun prune() {
        val files = directory.listFiles()?.filter { it.isFile && it.extension == "img" }
            ?.sortedBy { it.lastModified() }.orEmpty()
        var total = files.sumOf { it.length() }
        for (file in files) {
            if (total <= MAX_CACHE_BYTES) break
            val length = file.length()
            if (file.delete()) total -= length
        }
    }
    companion object {
        private val LOCK = Mutex()
        private const val MAX_IMAGE_BYTES = 20 * 1024 * 1024
        private const val MAX_CACHE_BYTES = 128L * 1024 * 1024
    }
}
