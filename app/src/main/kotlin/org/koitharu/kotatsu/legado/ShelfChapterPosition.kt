package org.koitharu.kotatsu.legado

/** One-based position in the cached chapter directory, not a completion percentage. */
internal object ShelfChapterPosition {
    fun fraction(number: Int, total: Int): Float? =
        if (total > 0 && number in 1..total) number.toFloat() / total else null
}
