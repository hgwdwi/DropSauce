package org.koitharu.kotatsu.local.data

import java.io.File
import java.util.Locale

/**
 * A presentation-level classification for the local library.
 *
 * This does not mutate Manga tags or persisted metadata. EPUB is checked first; other folders reuse
 * the repository's existing manga-content predicate rather than treating index.json as a type tag.
 */
enum class LocalShelf {
    ALL,
    COMICS,
    NOVELS,
}

internal object LocalShelfClassifier {

    fun classify(file: File): LocalShelf {
        if (!file.isDirectory) return classifyArchive(file.extension)
        // LocalMangaParser recognises EPUB collections only when EPUBs are direct children.
        val children = file.listFiles() ?: return LocalShelf.ALL
        if (children.any { it.isFile && it.extension.equals("epub", ignoreCase = true) }) {
            return LocalShelf.NOVELS
        }
        // Reuse the repository's bounded storage scan. This avoids walking an entire
        // imported folder tree every time the local list is rebuilt.
        return if (file.hasMangaContent()) LocalShelf.COMICS else LocalShelf.ALL
    }

    private fun classifyArchive(extension: String): LocalShelf = when (extension.lowercase(Locale.ROOT)) {
        "epub" -> LocalShelf.NOVELS
        in COMIC_ARCHIVE_EXTENSIONS -> LocalShelf.COMICS
        else -> LocalShelf.ALL
    }

    private val COMIC_ARCHIVE_EXTENSIONS = setOf("cbz", "cbr", "zip", "pdf")
}
