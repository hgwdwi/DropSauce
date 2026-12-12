package io.github.hgwdwi.tsubakireader.next.reader

import android.content.Context
import android.graphics.Bitmap
import io.github.hgwdwi.tsubakireader.next.source.MangaImageDecoder
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

class MangaReaderStore(context: Context) {
    private val app = context.applicationContext
    private val directory = File(app.cacheDir, "manga-reader-v1")
    private val offline = MangaOfflineChapterStore(app)
    private val prefs = app.getSharedPreferences("manga-reader-progress-v1", Context.MODE_PRIVATE)

    fun mode(): MangaReadingMode = runCatching {
        MangaReadingMode.valueOf(prefs.getString("mode", MangaReadingMode.VERTICAL.name).orEmpty())
    }.getOrDefault(MangaReadingMode.VERTICAL)

    fun saveMode(mode: MangaReadingMode) {
        prefs.edit().putString("mode", mode.name).apply()
    }

    fun restore(session: MangaReaderSession) =
        restorePage(prefs.getInt("page:" + session.progressKey, 0), session.pages.size)

    fun save(session: MangaReaderSession, position: Int) {
        prefs.edit().putInt("page:" + session.progressKey, restorePage(position, session.pages.size)).apply()
    }

    /**
     * Loads one page without serializing unrelated pages behind a network request.
     *
     * A striped per-key mutex coalesces duplicate requests for the same page, while a
     * shared semaphore bounds simultaneous network/decode work. Cache metadata and
     * pruning remain protected by a short global lock; that lock is never held while
     * waiting for a source or decoding an image.
     */
    suspend fun image(session: MangaReaderSession, position: Int, refresh: Boolean = false): Bitmap =
        withContext(Dispatchers.IO) {
            val key = session.cacheKey(position)
            val target = File(directory, "$key.img")
            val requestEpoch = CACHE_EPOCH.get()
            val keyLock = KEY_LOCKS[(key.hashCode() and Int.MAX_VALUE) % KEY_LOCKS.size]

            keyLock.withLock {
                // Persistent chapter files take precedence over the evictable reader cache
                // and remain readable even when the source is temporarily unavailable.
                val offlineBytes = offline.readPage(session, position)
                if (offlineBytes != null) {
                    val offlineBitmap = try {
                        MangaImageDecoder.decode(offlineBytes)
                    } catch (_: Exception) {
                        null
                    }
                    if (offlineBitmap != null) return@withLock offlineBitmap
                    offline.delete(session.chapterKey)
                }

                Files.createDirectories(directory.toPath())

                if (refresh) {
                    CACHE_LOCK.withLock { target.delete() }
                }

                // Only inspect file metadata under the global lock. Reading up to 20 MiB
                // and decoding happen outside it so unrelated cached pages remain independent.
                val cacheCandidate = CACHE_LOCK.withLock {
                    when {
                        !target.isFile -> false
                        target.length() !in 1..MAX_IMAGE_BYTES.toLong() -> {
                            target.delete()
                            false
                        }
                        else -> true
                    }
                }
                val cachedBytes = if (cacheCandidate) {
                    runCatching { target.readBytes() }
                        .getOrNull()
                        ?.takeIf { it.size in 1..MAX_IMAGE_BYTES }
                } else {
                    null
                }
                if (cacheCandidate && cachedBytes == null) {
                    CACHE_LOCK.withLock { target.delete() }
                }

                val cachedBitmap = cachedBytes?.let { bytes ->
                    try {
                        MangaImageDecoder.decode(bytes)
                    } catch (_: Exception) {
                        null
                    }
                }

                if (cachedBitmap != null) {
                    CACHE_LOCK.withLock {
                        if (CACHE_EPOCH.get() == requestEpoch && target.isFile) {
                            target.setLastModified(System.currentTimeMillis())
                        }
                    }
                    cachedBitmap
                } else {
                    if (cachedBytes != null) {
                        CACHE_LOCK.withLock { target.delete() }
                    }

                    coroutineContext.ensureActive()
                    val (bytes, bitmap) = DOWNLOAD_SLOTS.withPermit {
                        coroutineContext.ensureActive()
                        val fetched = session.engine.fetchImage(session.source, session.pages[position])
                        coroutineContext.ensureActive()
                        require(fetched.size in 1..MAX_IMAGE_BYTES) { "图片大小无效" }
                        fetched to MangaImageDecoder.decode(fetched)
                    }

                    try {
                        coroutineContext.ensureActive()
                        if (CACHE_EPOCH.get() == requestEpoch) {
                            val temp = File(directory, "$key.part")
                            try {
                                // Write the potentially large encoded image before taking CACHE_LOCK.
                                temp.writeBytes(bytes)
                                coroutineContext.ensureActive()
                                CACHE_LOCK.withLock {
                                    // clearCache() invalidates writes from requests that began before it.
                                    if (CACHE_EPOCH.get() == requestEpoch) {
                                        Files.move(
                                            temp.toPath(),
                                            target.toPath(),
                                            StandardCopyOption.REPLACE_EXISTING,
                                            StandardCopyOption.ATOMIC_MOVE
                                        )
                                        target.setLastModified(System.currentTimeMillis())
                                        pruneLocked()
                                    }
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                // Cache failure must not prevent reading an otherwise valid image.
                            } finally {
                                temp.delete()
                            }
                        }
                        coroutineContext.ensureActive()
                        bitmap
                    } catch (e: Throwable) {
                        bitmap.recycle()
                        throw e
                    }
                }
            }
        }

    suspend fun prefetch(session: MangaReaderSession, position: Int) = coroutineScope {
        // Fetch the next two logical pages together. DOWNLOAD_SLOTS still enforces the
        // global limit of two simultaneous network/decode operations.
        prefetchPositions(position, session.pages.size).map { next ->
            async {
                coroutineContext.ensureActive()
                // Keep only encoded files, not decoded bitmaps, for off-screen prefetch.
                try {
                    image(session, next).recycle()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // A visible page has its own retry action.
                }
            }
        }.awaitAll()
        Unit
    }

    suspend fun clearCache() {
        // Invalidate any older in-flight fetch before removing current cache entries.
        CACHE_EPOCH.incrementAndGet()
        withContext(Dispatchers.IO) {
            CACHE_LOCK.withLock {
                directory.listFiles()?.forEach { it.delete() }
                Unit
            }
        }
    }

    /** Must be called with CACHE_LOCK held. */
    private fun pruneLocked() {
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
        private val CACHE_LOCK = Mutex()
        private val KEY_LOCKS = Array(KEY_LOCK_STRIPES) { Mutex() }
        private val DOWNLOAD_SLOTS = Semaphore(MAX_PARALLEL_IMAGE_LOADS)
        private val CACHE_EPOCH = AtomicLong(0)

        private const val MAX_IMAGE_BYTES = 20 * 1024 * 1024
        private const val MAX_CACHE_BYTES = 128L * 1024 * 1024
        private const val KEY_LOCK_STRIPES = 64
        private const val MAX_PARALLEL_IMAGE_LOADS = 2
    }
}
