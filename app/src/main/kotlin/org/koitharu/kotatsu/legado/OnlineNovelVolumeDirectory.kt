package org.koitharu.kotatsu.legado

/** Presentation only. Groups follow contiguous original directory order, not title identity. */
internal object OnlineNovelVolumeDirectory {
    data class Group(val start: Int, val endExclusive: Int, val title: String?)
    sealed interface Row {
        val key: String
        data class Header(val start: Int, val title: String, val count: Int,
                          val expanded: Boolean, val endExclusive: Int) : Row {
            override val key: String get() = "volume:$start"
        }
        data class Chapter(val index: Int) : Row {
            override val key: String get() = "chapter:$index"
        }
    }

    fun groups(chapters: List<LegadoCssReader.Chapter>): List<Group> {
        if (chapters.isEmpty()) return emptyList()
        val result = ArrayList<Group>()
        fun title(index: Int) = chapters[index].volumeTitle?.takeIf { it.isNotBlank() }
        var start = 0
        for (index in 1..chapters.size) {
            if (index == chapters.size || title(index) != title(start)) {
                result.add(Group(start, index, title(start)))
                start = index
            }
        }
        return result
    }

    fun rows(groups: List<Group>, matches: List<Int>, collapsed: Set<Int>, searching: Boolean): List<Row> {
        val visible = matches.toHashSet()
        val result = ArrayList<Row>()
        for (group in groups) {
            val selected = (group.start until group.endExclusive).filter { it in visible }
            if (selected.isEmpty()) continue
            val expanded = group.title == null || searching || group.start !in collapsed
            group.title?.let { result.add(Row.Header(group.start, it, selected.size, expanded, group.endExclusive)) }
            if (expanded) selected.mapTo(result) { Row.Chapter(it) }
        }
        return result
    }

    fun initialIndex(rows: List<Row>, current: Int?): Int {
        if (current == null || rows.isEmpty()) return 0
        val chapter = rows.indexOfFirst { it is Row.Chapter && it.index == current }
        if (chapter >= 0) return chapter
        val heading = rows.indexOfFirst { it is Row.Header && current in it.start until it.endExclusive }
        if (heading >= 0) return heading
        return rows.indexOfFirst { when (it) {
            is Row.Chapter -> it.index >= current
            is Row.Header -> it.start >= current
        } }.takeIf { it >= 0 } ?: rows.lastIndex
    }
}
