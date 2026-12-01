package org.koitharu.kotatsu.legado

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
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
    private val gate = IllustrationLoadGate<String>(2)
    // Preserve serialized network requests for the reader's source session/cookies.
    private val networkLock = Mutex()
    private val memory = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    suspend fun load(url: String): Bitmap {
        val target = LegadoUrl.parse(url)
        require(target.username.isEmpty() && target.password.isEmpty() &&
            LegadoRedirectPolicy.isSameOrigin(LegadoUrl.parse(sourceUrl), target))
        // Android LruCache is synchronized; hits need not wait for unrelated network work.
        memory.get(url)?.let { return it }
        return gate.withKey(url) {
            memory.get(url)?.let { return@withKey it }
            gate.withDecodePermit {
                val bitmap = withContext(Dispatchers.IO) {
                    val cached = runCatching { disk.readImage(bookUrl, url) }.getOrNull()
                    val decoded = cached?.let { runCatching { decodeCached(it) }.getOrNull() }
                    coroutineContext.ensureActive()
                    if (decoded != null) decoded else {
                        if (offline) throw IOException("Illustration not cached")
                        val asset = networkLock.withLock { reader.illustration(url) }
                        coroutineContext.ensureActive()
                        // Network asset has already passed MIME, signature and bounds validation.
                        val image = decode(asset)
                        coroutineContext.ensureActive()
                        runCatching { disk.writeImage(bookUrl, url, asset.bytes) }
                        image
                    }
                }
                coroutineContext.ensureActive()
                memory.put(url, bitmap)
                bitmap
            }
        }
    }

    private fun decodeCached(bytes: ByteArray): Bitmap {
        val bounds = androidIllustrationBounds(bytes)
        return decode(NovelIllustration(requireNotNull(bounds.mime), bytes, bounds.width, bounds.height))
    }

    private fun decode(asset: NovelIllustration): Bitmap {
        val options = BitmapFactory.Options().apply {
            inSampleSize = IllustrationSampling.sampleSize(asset.width, asset.height)
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inScaled = false
        }
        val bitmap = BitmapFactory.decodeByteArray(asset.bytes, 0, asset.bytes.size, options)
            ?: throw IOException("Illustration decode failed")
        if (maxOf(bitmap.width, bitmap.height) > IllustrationSampling.MAX_DECODE_SIDE ||
            bitmap.allocationByteCount > IllustrationSampling.MAX_DECODE_SIDE * IllustrationSampling.MAX_DECODE_SIDE * 4) {
            bitmap.recycle() // Not published or cached yet.
            throw IOException("Illustration exceeds decoded bounds")
        }
        return bitmap
    }
}
