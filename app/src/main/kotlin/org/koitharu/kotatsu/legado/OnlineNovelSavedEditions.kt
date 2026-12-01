package org.koitharu.kotatsu.legado

import java.text.Normalizer
import java.util.Locale

/** Metadata evidence only; no inferred equivalence, persisted link, merge or checkpoint changes. */
internal object OnlineNovelSavedEditions {
    enum class Evidence { TITLE_AND_AUTHOR, TITLE_ONLY, AUTHOR_CONFLICT }
    data class Candidate(val entry: OnlineNovelShelfStore.Entry, val evidence: Evidence)

    private fun normalized(value: String?): String =
        Normalizer.normalize(value.orEmpty(), Normalizer.Form.NFKC)
            .trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)

    fun match(anchor: OnlineNovelShelfStore.Entry, entries: List<OnlineNovelShelfStore.Entry>): List<Candidate> {
        val title = normalized(anchor.title)
        val author = normalized(anchor.author)
        if (title.isBlank()) return emptyList()
        return entries.asSequence()
            .filter { it.sourceUrl != anchor.sourceUrl || it.bookUrl != anchor.bookUrl }
            .filter { normalized(it.title) == title }
            .distinctBy { it.sourceUrl to it.bookUrl }
            .map { entry ->
                val other = normalized(entry.author)
                Candidate(entry, when {
                    author.isEmpty() || other.isEmpty() -> Evidence.TITLE_ONLY
                    author == other -> Evidence.TITLE_AND_AUTHOR
                    else -> Evidence.AUTHOR_CONFLICT
                })
            }
            .sortedWith(compareBy<Candidate> { it.evidence.ordinal }
                .thenByDescending { it.entry.addedAt }
                .thenBy { it.entry.sourceUrl }.thenBy { it.entry.bookUrl })
            .toList()
    }
}
