package io.github.hgwdwi.tsubakireader.next.reader

import android.content.Context
import android.graphics.Bitmap
import io.github.hgwdwi.tsubakireader.next.source.MangaImageDecoder
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

internal const val DEFAULT_STALE_PART_AGE_MILLIS = 24L * 60L * 60L * 1000L

/**
 * Removes orphaned cache writes and least-recently-used encoded pages.
 * Fresh .part files are left alone because another request may still be writing them;
 * abandoned partial writes older than [stalePartAgeMillis] are safe to remove.
 */
internal fun pruneReaderCacheFiles(
    directory: File,
    maxBytes: Long,
    nowMillis: Long = System.currentTimeMillis(),
    stalePartAgeMillis: Long = DEFAULT_STALE_PART_AGE_MILLIS,
): List<String> {
    require(maxBytes >= 0L)
    require(stalePartAgeMillis > 0L)

    val staleBefore = nowMillis - stalePartAgeMillis
    directory.listFiles()
        ?.filter { it.isFile && it.extension == "part" }
        ?.forEach { file ->
            val modifiedAt = file.lastModified()
            val stale = modifiedAt <= 0L ||
                (nowMillis >= modifiedAt && modifiedAt <= staleBefore)
            if (stale) file.delete()
        }

    val files = directory.listFiles()?.filter { it.isFile && it.extension == "img" }
        ?.sortedBy { it.lastModified() }.orEmpty()
    var total = files.sumOf { it.length() }
    val evicted = mutableListOf<String>()
    for (file in files) {
        if (total <= maxBytes) break
        val length = file.length()
        if (file.delete()) {
            total -= length
            evicted += file.name
        }
    }
    return evicted
}

class MangaReaderStore(context: Context) {
    private val app = context.applicationContext
    private val directory = File(app.cacheDir, "manga-reader-v1")
    private val offline = MangaOfflineChapterStore(app)
    private val prefs = app.getSharedPreferences("manga-reader-progress-v1", Context.MODE_PRIVATE)
    private val prefetchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefetchScheduler = MangaPageLoadScheduler(prefetchScope) { session, position ->
        prefetchPage(session, position)
    }

    init {
        // A process can die between writing a .part file and atomically renaming it.
        // Sweep stale partials off the UI thread when a reader store is first created.
        prefetchScope.launch {
            CACHE_LOCK.withLock { pruneLocked() }
        }
    }

    fun mode(): MangaReadingMode = savedMode(app)

    fun saveMode(mode: MangaReadingMode) = persistMode(app, mode)

    fun restore(session: MangaReaderSession) =
        restorePage(prefs.getInt("page:" + session.progressKey, 0), session.pages.size)

    fun save(session: MangaReaderSession, position: Int) {
        prefs.edit().putInt("page:" + session.progressKey, restorePage(position, session.pages.size)).apply()
    }

    /** Persists the inner scroll position of a tall, region-decoded page. */
    fun restoreTileScrollPosition(pageKey: String, geometryKey: String, tileCount: Int): Pair<Int, Int> {
        require(tileCount > 0)
        if (prefs.getString("tile-geometry:$pageKey", null) != geometryKey) return 0 to 0
        val tileIndex = prefs.getInt("tile-index:$pageKey", 0).coerceIn(0, tileCount - 1)
        val scrollOffset = prefs.getInt("tile-offset:$pageKey", 0).coerceAtLeast(0)
        return tileIndex to scrollOffset
    }

    fun saveTileScrollPosition(
        pageKey: String,
        geometryKey: String,
        tileIndex: Int,
        scrollOffset: Int,
        tileCount: Int,
    ) {
        require(tileCount > 0)
        prefs.edit()
            .putString("tile-geometry:$pageKey", geometryKey)
            .putInt("tile-index:$pageKey", tileIndex.coerceIn(0, tileCount - 1))
            .putInt("tile-offset:$pageKey", scrollOffset.coerceAtLeast(0))
            .apply()
    }

    /** Replaces any older speculative page-load plan. */
    fun schedulePrefetch(session: MangaReaderSession, position: Int) {
        prefetchScheduler.schedule(session, position)
    }

    /** Visible page loads call this before fetching so speculative work yields its permit. */
    fun cancelPrefetch() {
        prefetchScheduler.cancelPrefetch()
    }

    /** Releases reader-owned background work when the screen leaves composition. */
    fun dispose() {
        prefetchScheduler.cancelAll()
        prefetchScope.cancel()
    }

    /**
     * Loads one page without serializing unrelated pages behind a network request.
     *
     * A striped per-key mutex coalesces duplicate requests for the same page, while a
     * priority-aware scheduler bounds simultaneous network fetches and admits visible pages first.
     * Cache metadata and pruning remain protected by a short global lock; that lock is never held
     * while waiting for a source or decoding a Bitmap.
     */
    suspend fun imageBytes(
        session: MangaReaderSession,
        position: Int,
        refresh: Boolean = false,
    ): ByteArray = imageBytesForReader(
        session = session,
        position = position,
        refresh = refresh,
        priority = ReaderImageRequestPriority.VISIBLE,
    )

    /** Loads encoded bytes at the priority assigned by the reader viewport. */
    internal suspend fun imageBytesForReader(
        session: MangaReaderSession,
        position: Int,
        refresh: Boolean = false,
        priority: ReaderImageRequestPriority,
    ): ByteArray = imageBytesInternal(
        session = session,
        position = position,
        refresh = refresh,
        priority = priority,
    )

    private suspend fun imageBytesInternal(
        session: MangaReaderSession,
        position: Int,
        refresh: Boolean,
        priority: ReaderImageRequestPriority,
    ): ByteArray = withContext(Dispatchers.IO) {
        val key = session.cacheKey(position)
        val target = File(directory, "$key.img")
        val requestEpoch = CACHE_EPOCH.get()
        val keyLock = KEY_LOCKS[(key.hashCode() and Int.MAX_VALUE) % KEY_LOCKS.size]

        keyLock.withLock {
            // Persistent chapter files take precedence over the evictable reader cache.
            val offlineBytes = offline.readPage(session, position)
            if (offlineBytes != null) {
                val validOffline = runCatching { MangaImageDecoder.inspect(offlineBytes) }.isSuccess
                if (validOffline) return@withLock offlineBytes
                offline.delete(session.chapterKey)
            }

            Files.createDirectories(directory.toPath())

            if (refresh) {
                CACHE_LOCK.withLock { target.delete() }
            }

            // Inspect metadata under the global lock only. Reading bytes and checking
            // image bounds happen outside it so unrelated pages remain independent.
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

            val cachedIsValid = cachedBytes?.let { bytes ->
                runCatching { MangaImageDecoder.inspect(bytes) }.isSuccess
            } == true

            if (cachedIsValid) {
                CACHE_LOCK.withLock {
                    if (CACHE_EPOCH.get() == requestEpoch && target.isFile) {
                        target.setLastModified(System.currentTimeMillis())
                    }
                }
                return@withLock cachedBytes!!
            }

            if (cachedBytes != null) {
                CACHE_LOCK.withLock { target.delete() }
            }

            coroutineContext.ensureActive()
            val bytes = DOWNLOAD_SCHEDULER.withPermit(priority) {
                coroutineContext.ensureActive()
                val fetched = session.engine.fetchImage(session.source, session.pages[position])
                coroutineContext.ensureActive()
                require(fetched.size in 1..MAX_IMAGE_BYTES) { "图片大小无效" }
                MangaImageDecoder.inspect(fetched)
                fetched
            }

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
                    // Cache failure must not prevent reading otherwise valid image bytes.
                } finally {
                    temp.delete()
                }
            }
            coroutineContext.ensureActive()
            bytes
        }
    }

    /** Decodes a normal page to one bounded Bitmap for paged reading. */
    suspend fun image(session: MangaReaderSession, position: Int, refresh: Boolean = false): Bitmap =
        withContext(Dispatchers.IO) {
            MangaImageDecoder.decode(imageBytes(session, position, refresh))
        }

    /**
     * Compatibility entry point for deterministic callers/tests. Production UI uses
     * [schedulePrefetch], which is cancellable and keeps only the newest plan alive.
     */
    suspend fun prefetch(session: MangaReaderSession, position: Int) {
        prefetchPositions(position, session.pages.size).forEach { next ->
            prefetchPage(session, next)
        }
    }

    internal suspend fun prefetchPage(session: MangaReaderSession, position: Int) {
        coroutineContext.ensureActive()
        try {
            // Keep encoded files only; never retain decoded off-screen Bitmaps.
            imageBytesInternal(
                session = session,
                position = position,
                refresh = false,
                priority = ReaderImageRequestPriority.PREFETCH,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // A visible page has its own retry action.
        }
    }

    suspend fun clearCache() {
        // Stop speculative work and invalidate older in-flight fetches before pruning.
        cancelPrefetch()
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
        pruneReaderCacheFiles(directory, MAX_CACHE_BYTES)
    }

    companion object {
        fun savedMode(context: Context): MangaReadingMode = runCatching {
            val preferences = context.applicationContext.getSharedPreferences(
                "manga-reader-progress-v1", Context.MODE_PRIVATE
            )
            MangaReadingMode.valueOf(
                preferences.getString("mode", MangaReadingMode.VERTICAL.name).orEmpty()
            )
        }.getOrDefault(MangaReadingMode.VERTICAL)

        fun persistMode(context: Context, mode: MangaReadingMode) {
            context.applicationContext.getSharedPreferences(
                "manga-reader-progress-v1", Context.MODE_PRIVATE
            ).edit().putString("mode", mode.name).apply()
        }

        fun savedPage(context: Context, session: MangaReaderSession): Int {
            val preferences = context.applicationContext.getSharedPreferences(
                "manga-reader-progress-v1", Context.MODE_PRIVATE
            )
            return restorePage(
                preferences.getInt("page:" + session.progressKey, 0),
                session.pages.size,
            )
        }

        private val CACHE_LOCK = Mutex()
        private val KEY_LOCKS = Array(KEY_LOCK_STRIPES) { Mutex() }
        private val DOWNLOAD_SCHEDULER = ReaderImageRequestScheduler(MAX_PARALLEL_IMAGE_LOADS)
        private val CACHE_EPOCH = AtomicLong(0)

        private const val MAX_IMAGE_BYTES = 20 * 1024 * 1024
        private const val MAX_CACHE_BYTES = 128L * 1024 * 1024
        private const val KEY_LOCK_STRIPES = 64
        private const val MAX_PARALLEL_IMAGE_LOADS = 2
    }
}
