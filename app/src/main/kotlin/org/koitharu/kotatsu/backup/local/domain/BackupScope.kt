package org.koitharu.kotatsu.backup.local.domain

/** Scope for new native backups. Legacy restore remains independent. */
object BackupScope {
    val selectable: Set<BackupSection> get() = BackupSection.entries.filterTo(linkedSetOf()) {
        it != BackupSection.INDEX && it != BackupSection.SOURCE_SETTINGS
    }

    // General settings are opt-in for manual exports. Extension source preferences are
    // excluded because arbitrary extension keys cannot be reliably classified as credentials.
    val default: Set<BackupSection> get() = selectable - BackupSection.SETTINGS - BackupSection.LEGADO_LIBRARY

    fun normalize(requested: Set<BackupSection>): Set<BackupSection> {
        require(requested.all { it in selectable }) { "Unsupported export section" }
        val result = requested.toMutableSet()
        if (BackupSection.FAVOURITES in result) result.add(BackupSection.CATEGORIES)
        if (BackupSection.STATS in result) result.add(BackupSection.HISTORY)
        return result
    }

    fun toggle(current: Set<BackupSection>, section: BackupSection): Set<BackupSection> {
        require(section in selectable)
        val result = current.toMutableSet()
        if (!result.add(section)) {
            result.remove(section)
            if (section == BackupSection.CATEGORIES) result.remove(BackupSection.FAVOURITES)
            if (section == BackupSection.HISTORY) result.remove(BackupSection.STATS)
        }
        return normalize(result)
    }

    fun parse(names: List<String>): Set<BackupSection> =
        normalize(names.map { BackupSection.valueOf(it) }.toSet()).also { require(it.isNotEmpty()) }

    fun ordered(requested: Set<BackupSection>): List<BackupSection> {
        val selected = normalize(requested)
        require(selected.isNotEmpty()) { "Empty backup scope" }
        return BackupSection.entries.filter { it == BackupSection.INDEX || it in selected }
    }
}
