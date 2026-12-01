package org.koitharu.kotatsu.legado

/** Foreground-session reminder; no background scheduling or forced rest. */
internal object ReadingBreakTimer {
    val choices = listOf(0, 20, 30, 45, 60)
    fun normalize(minutes: Int): Int = minutes.takeIf { it in choices } ?: 0

    fun advance(elapsedMs: Long, deltaMs: Long, minutes: Int): Long {
        val limit = normalize(minutes) * 60_000L
        if (limit == 0L) return 0L
        // Large scheduling gaps must not be counted as reading time.
        return (elapsedMs.coerceIn(0L, limit) + deltaMs.coerceIn(0L, 2_000L)).coerceAtMost(limit)
    }

    fun due(elapsedMs: Long, minutes: Int): Boolean =
        normalize(minutes) > 0 && elapsedMs >= minutes * 60_000L
}
