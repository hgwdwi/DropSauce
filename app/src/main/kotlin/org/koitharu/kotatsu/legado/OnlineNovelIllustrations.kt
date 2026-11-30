package org.koitharu.kotatsu.legado

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.koitharu.kotatsu.local.data.input.NovelIllustration
import java.io.IOException

/** Cache-first, validated, downsampled images; never delegates remote URLs to an image loader. */
internal class OnlineNovelIllustrations(
    private val reader: LegadoHttpReader,
    private val disk: OnlineNovelDiskCache,
    private val bookUrl: String,
    private val sourceUrl: String,
    private val offline: Boolean,
) {
    private val lock = Mutex()
    private val memory = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    suspend fun load(url: String): Bitmap = lock.withLock {
        val target = LegadoUrl.parse(url)
        require(target.username.isEmpty() && target.password.isEmpty() &&
            LegadoRedirectPolicy.isSameOrigin(LegadoUrl.parse(sourceUrl), target))
        memory.get(url)?.let { return@withLock it }
        val bitmap = withContext(Dispatchers.IO) {
            val cached = runCatching { disk.readImage(bookUrl, url) }.getOrNull()
            val decoded = cached?.let { runCatching { decode(it) }.getOrNull() }
            if (decoded != null) decoded else {
                if (offline) throw IOException("Illustration not cached")
                val asset = reader.illustration(url)
                val image = decode(asset.bytes)
                runCatching { disk.writeImage(bookUrl, url, asset.bytes) }
                image
            }
        }
        memory.put(url, bitmap)
        bitmap
    }

    private fun decode(bytes: ByteArray): Bitmap {
        val bounds = androidIllustrationBounds(bytes)
        NovelIllustration(requireNotNull(bounds.mime), bytes, bounds.width, bounds.height)
        var sample = 1
        while (maxOf(bounds.width, bounds.height) / sample > 1600) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            ?: throw IOException("Illustration decode failed")
    }
}
