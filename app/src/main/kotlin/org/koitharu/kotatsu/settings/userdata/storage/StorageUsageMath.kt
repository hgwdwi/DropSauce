package org.koitharu.kotatsu.settings.userdata.storage

internal object StorageUsageMath {
    fun remainingCache(total: Long, pages: Long, novels: Long): Long =
        ((total.coerceAtLeast(0L) - pages.coerceAtLeast(0L)).coerceAtLeast(0L) -
            novels.coerceAtLeast(0L)).coerceAtLeast(0L)

    fun fraction(bytes: Long, total: Double): Float =
        if (total <= 0.0 || !total.isFinite()) 0f
        else (bytes.coerceAtLeast(0L).toDouble() / total).coerceIn(0.0, 1.0).toFloat()
}
