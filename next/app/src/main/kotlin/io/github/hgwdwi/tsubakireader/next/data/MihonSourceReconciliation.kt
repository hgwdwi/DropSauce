package io.github.hgwdwi.tsubakireader.next.data

/** Retain historical records; verification is bound to the currently loaded APK. */
internal object MihonSourceReconciliation {
    const val CLASSIFICATION = "MANGA_MIHO_APK"
    const val UNAVAILABLE = "EXTENSION_UNAVAILABLE"
    private const val UNVERIFIED = "IMPORTED_UNVERIFIED"

    data class Plan(val inserts: List<SourceRecordEntity>, val updates: List<SourceRecordEntity>)

    fun plan(existing: List<SourceRecordEntity>, discovered: List<SourceRecordEntity>): Plan {
        require(discovered.all { it.classification == CLASSIFICATION })
        require(discovered.map { it.id }.distinct().size == discovered.size)
        val previous = existing.filter { it.classification == CLASSIFICATION }.associateBy { it.id }
        val active = discovered.associateBy { it.id }
        val inserts = mutableListOf<SourceRecordEntity>()
        val updates = mutableListOf<SourceRecordEntity>()
        for (candidate in discovered) {
            val old = previous[candidate.id]
            if (old == null) {
                require(existing.none { it.id == candidate.id }) { "Mihon source ID collision" }
                inserts += candidate.copy(enabled = false, verificationState = UNVERIFIED)
                continue
            }
            val unchanged = old.sourcePackHash == candidate.sourcePackHash &&
                old.sourceUrl == candidate.sourceUrl && old.rawJson == candidate.rawJson &&
                old.verificationState != UNAVAILABLE
            val next = candidate.copy(
                importedAtEpochMs = old.importedAtEpochMs,
                originalEnabled = old.originalEnabled,
                enabled = unchanged && old.enabled && old.verificationState == "MANGA_ACCEPTANCE_PASSED" && old.mangaAcceptanceJson.isNotBlank(),
                verificationState = if (unchanged) old.verificationState else UNVERIFIED,
                mangaAcceptanceJson = if (unchanged) old.mangaAcceptanceJson else ""
            )
            if (next != old) updates += next
        }
        for (old in previous.values) {
            if (old.id !in active) {
                val next = old.copy(enabled = false, verificationState = UNAVAILABLE, mangaAcceptanceJson = "")
                if (next != old) updates += next
            }
        }
        return Plan(inserts, updates)
    }
}
