package org.koitharu.kotatsu.local.data

import org.koitharu.kotatsu.parsers.model.MangaPage
import java.nio.ByteBuffer
import java.security.MessageDigest

/** Shared identity for native page previews, reading and chapter downloads, not cover images. */
internal object NativePageCacheKey {
    fun create(page: MangaPage): String = create(page.source.name, page.id, page.url)

    fun create(sourceName: String, pageId: Long, pageUrl: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        for (field in listOf("native-page-v2", sourceName, pageId.toString(), pageUrl)) {
            val bytes = field.toByteArray(Charsets.UTF_8)
            digest.update(ByteBuffer.allocate(Int.SIZE_BYTES).putInt(bytes.size).array())
            digest.update(bytes)
        }
        return "nativepagev2-" + digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}
