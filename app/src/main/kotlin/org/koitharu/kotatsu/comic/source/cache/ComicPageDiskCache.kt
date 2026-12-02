package org.koitharu.kotatsu.comic.source.cache

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.Buffer
import org.koitharu.kotatsu.comic.source.ComicPage
import org.koitharu.kotatsu.core.util.ext.toMimeTypeOrNull
import org.koitharu.kotatsu.local.data.LocalStorageCache
import org.koitharu.kotatsu.legado.ComicPageAsset
import java.nio.ByteBuffer
import java.security.MessageDigest

internal data class CachedComicPageImage(
    val mime: String,
    val bytes: ByteArray,
)

/**
 * Encoded comic pages stored in the existing bounded PageCache.
 *
 * The key is namespaced and hashes source configuration plus the complete page identity, so
 * identical URLs from different sources/configurations cannot collide or expose source settings.
 */
internal class ComicPageDiskCache(
    private val storage: LocalStorageCache,
) {
    suspend fun get(page: ComicPage, sourceScope: String): CachedComicPageImage? {
        val key = ComicPageCacheKey.create(page, sourceScope)
        val file = storage[key] ?: return null
        val mime = when (file.extension.lowercase()) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            else -> return null
        }
        val bytes = withContext(Dispatchers.IO) {
            val length = file.length()
            if (length !in 1..MAX_BYTES.toLong()) {
                null
            } else {
                file.readBytes().takeIf { it.size.toLong() == length && it.isNotEmpty() }
            }
        } ?: return null
        return CachedComicPageImage(mime, bytes)
    }

    suspend fun put(
        page: ComicPage,
        sourceScope: String,
        mime: String,
        bytes: ByteArray,
    ) {
        require(bytes.size in 1..MAX_BYTES) { "Comic page exceeds the disk-cache size limit" }
        val normalizedMime = mime.lowercase()
        require(normalizedMime == "image/jpeg" || normalizedMime == "image/png") {
            "Unsupported comic page MIME type"
        }
        val mimeType = requireNotNull(normalizedMime.toMimeTypeOrNull())
        storage.set(
            ComicPageCacheKey.create(page, sourceScope),
            Buffer().write(bytes),
            mimeType,
        )
    }

    private companion object {
        const val MAX_BYTES = ComicPageAsset.MAX_BYTES
    }
}

internal object ComicPageCacheKey {
    private const val VERSION = "comic-page-cache-v1"
    private const val PREFIX = "comicv1-"
    private const val HEX = "0123456789abcdef"

    fun create(page: ComicPage, sourceScope: String): String {
        val fields = listOf(
            VERSION,
            page.sourceId,
            sourceScope,
            page.chapterUrl,
            page.url,
            page.index.toString(),
        )
        val digest = MessageDigest.getInstance("SHA-256")
        fields.forEach { field ->
            val bytes = field.toByteArray(Charsets.UTF_8)
            digest.update(ByteBuffer.allocate(Int.SIZE_BYTES).putInt(bytes.size).array())
            digest.update(bytes)
        }
        val hash = digest.digest()
        val encoded = CharArray(hash.size * 2)
        hash.forEachIndexed { index, byte ->
            val value = byte.toInt() and 0xff
            encoded[index * 2] = HEX[value ushr 4]
            encoded[index * 2 + 1] = HEX[value and 0x0f]
        }
        return PREFIX + String(encoded)
    }
}
