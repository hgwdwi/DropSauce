package org.koitharu.kotatsu.local.domain

import java.text.Normalizer
import java.util.Locale

/** Conservative read-only series grouping. Ambiguous titles remain independent. */
internal object NovelSeries {
    data class Identity(val name: String, val volume: Double?)
    data class Entry<T>(val item: T, val title: String, val authors: Set<String>, val identity: Identity?)
    data class Group<T>(val name: String, val volumes: List<Entry<T>>)

    private val suffix = Regex("""^(.+?)[\s　]*(?:第\s*([0-9]+(?:\.[0-9]+)?)\s*[卷巻]|(?:[\s　._-]+)(?:vol(?:ume)?\.?|巻|卷)\s*([0-9]+(?:\.[0-9]+)?)|[（(\[【]([0-9]+(?:\.[0-9]+)?)[）)\]】])$""", RegexOption.IGNORE_CASE)
    private fun normalized(value: String) = Normalizer.normalize(value, Normalizer.Form.NFKC)
        .trim().replace(Regex("""\s+"""), " ").lowercase(Locale.ROOT)

    fun identify(title: String, series: String? = null, position: String? = null): Identity? {
        val explicit = series?.trim()?.takeIf { it.isNotEmpty() }
        val match = suffix.matchEntire(Normalizer.normalize(title.trim(), Normalizer.Form.NFKC))
        val volume = match?.groupValues?.drop(2)?.firstOrNull { it.isNotBlank() }?.toDoubleOrNull()
        val number = position?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 } ?: volume
        val name = explicit ?: match?.groupValues?.get(1)?.trim()?.trimEnd('-', '.', '_', ' ') ?: return null
        if (name.isBlank() || number?.let { !it.isFinite() || it <= 0 || it > 10000 } == true) return null
        return Identity(name, number)
    }

    fun <T> group(entries: List<Entry<T>>): List<Group<T>> {
        return entries.filter { it.identity != null && it.authors.any(String::isNotBlank) }
            .groupBy { entry -> normalized(requireNotNull(entry.identity).name) to
                entry.authors.map(::normalized).filter(String::isNotBlank).distinct().sorted() }
            .values.filter { it.size >= 2 }
            .map { values ->
                val ordered = values.sortedWith(compareBy<Entry<T>> { it.identity?.volume ?: Double.POSITIVE_INFINITY }
                    .thenBy { normalized(it.title) })
                Group(requireNotNull(ordered.first().identity).name, ordered)
            }.sortedBy { normalized(it.name) }
    }
}
