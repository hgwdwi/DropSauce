package org.koitharu.kotatsu.legado

import java.security.MessageDigest

/** Length-prefixed identities prevent ambiguous concatenation; raw URLs never become paths. */
internal object BookWallpaperKey {
    private val pattern = Regex("[0-9a-f]{64}")
    fun valid(value: String): Boolean = pattern.matches(value)
    fun of(source: String, book: String): String {
        val identity = "${source.length}:$source${book.length}:$book"
        return MessageDigest.getInstance("SHA-256").digest(identity.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}
