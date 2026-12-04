package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.text.Normalizer
import java.util.Locale

/** Local registry metadata only: no rules evaluated and no source requests. */
internal object LegadoSourceDiscovery {
    enum class Status { ALL, READY, DISABLED, UNSUPPORTED, MANGA_REVIEW }

    private fun normalize(text: String) =
        Normalizer.normalize(text, Normalizer.Form.NFKC).trim().lowercase(Locale.ROOT)

    fun group(source: LegadoSourcePreflight.Inspection): String =
        (source.original["bookSourceGroup"] as? JsonPrimitive)?.contentOrNull.orEmpty().take(512)

    fun ready(source: LegadoSourcePreflight.Inspection): Boolean =
        source.enabled && source.supportedSubset

    fun select(sources: List<LegadoSourcePreflight.Inspection>, query: String,
               status: Status = Status.ALL): List<LegadoSourcePreflight.Inspection> {
        val term = normalize(query.take(128))
        return sources.filter { source ->
            (when (status) {
                Status.ALL -> true
                Status.READY -> ready(source)
                Status.DISABLED -> !source.enabled && source.supportedSubset
                Status.UNSUPPORTED -> !source.supportedSubset
                Status.MANGA_REVIEW -> LegadoMediaClassification.isMangaCandidate(source.original)
            }) && (term.isEmpty() || listOf(source.name, source.url, group(source))
                .any { normalize(it).contains(term) })
        }
    }

    /** Explicitly add matching visible ready sources, preserving existing selection and the global cap. */
    fun addVisible(selected: Set<String>, visible: List<LegadoSourcePreflight.Inspection>): Set<String> {
        require(selected.size <= LegadoBatchSearch.MAX_SOURCES)
        return selected + visible.asSequence().filter(::ready).map { it.url }
            .filterNot { it in selected }.distinct()
            .take(LegadoBatchSearch.MAX_SOURCES - selected.size).toList()
    }

    fun fingerprints(sources: List<LegadoSourcePreflight.Inspection>, selected: Set<String>): Map<String, String> {
        require(selected.size in 1..LegadoBatchSearch.MAX_SOURCES)
        val matches = sources.filter { ready(it) && it.url in selected }
        require(matches.size == selected.size && matches.map { it.url }.toSet() == selected)
        return matches.associate { it.url to OnlineNovelShelfStore.fingerprint(it) }
    }
}
