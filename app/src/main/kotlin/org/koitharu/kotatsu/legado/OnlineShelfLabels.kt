package org.koitharu.kotatsu.legado

import java.text.Normalizer

/** User labels, distinct from a book's manual group and source-provided metadata. */
internal object OnlineShelfLabels {
    const val MAX_PER_BOOK = 12
    const val MAX_LENGTH = 40

    fun normalize(raw: String): String {
        val value = Normalizer.normalize(raw.trim(), Normalizer.Form.NFC)
        require(value.isNotEmpty() && value.length <= MAX_LENGTH)
        require(value.none { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() })
        return value
    }

    fun validate(labels: List<String>) {
        require(labels.size <= MAX_PER_BOOK && labels == labels.distinct().sorted())
        require(labels.all { normalize(it) == it })
    }

    /** Rename or merge without increasing label count; other labels are untouched. */
    fun rename(existing: List<String>, from: String, to: String): List<String> {
        validate(existing)
        val old = normalize(from)
        val target = normalize(to)
        if (old == target || old !in existing) return existing
        return (existing.filterNot { it == old } + target).distinct().sorted().also(::validate)
    }

    fun edit(existing: List<String>, raw: String, add: Boolean): List<String> {
        validate(existing)
        val label = normalize(raw)
        val result = if (add) (existing + label).distinct().sorted() else existing.filterNot { it == label }
        validate(result)
        return result
    }
}
