package org.koitharu.kotatsu.legado

/** Read-only review snapshot; conversion eligibility is always decided by the production parser. */
internal object MangaBatchConversionReview {
    data class Row(val source: LegadoSourcePreflight.Inspection, val raw: String?, val blockers: List<String>)

    fun inspect(sources: List<LegadoSourcePreflight.Inspection>): List<Row> {
        require(sources.size <= 2000)
        return sources.filter { LegadoMediaClassification.isMangaCandidate(it.original) }.map { source ->
            val raw = runCatching { LegadoStaticMangaConverter.convert(source.original) }.getOrNull()
            Row(source, raw, if (raw == null) LegadoStaticMangaConverter.blockers(source.original) else emptyList())
        }
    }

    /** Revalidate selected snapshots immediately before registry write; never silently substitute a changed source. */
    fun selectedRaw(rows: List<Row>, current: List<LegadoSourcePreflight.Inspection>): List<String> {
        require(rows.isNotEmpty() && rows.size <= 2000)
        val byUrl = current.groupBy { it.url }
        return rows.map { row ->
            val source = requireNotNull(byUrl[row.source.url]?.singleOrNull())
            require(source.original == row.source.original) { "Source changed" }
            val candidate = LegadoStaticMangaConverter.convert(source.original)
            require(candidate == row.raw) { "Candidate changed" }
            candidate
        }
    }
}
