package org.koitharu.kotatsu.reader.ui.epub

import kotlin.math.floor

/** Shared drawing and hit-test geometry. Columns are ordered from right to left. */
internal data class VerticalPageGeometry(
    val width: Float,
    val height: Float,
    val margin: Float,
    val rowPitch: Float,
    val columnPitch: Float,
) {
    init {
        require(listOf(width, height, margin, rowPitch, columnPitch).all { it.isFinite() })
        require(width > 0 && height > 0 && margin >= 0 && rowPitch > 0 && columnPitch > 0)
    }
    val rows: Int get() = floor((height - 2 * margin) / rowPitch).toInt().coerceIn(0, 256)
    val columns: Int get() = floor((width - 2 * margin) / columnPitch).toInt().coerceIn(0, 128)
    val canLayout: Boolean get() = rows >= 2 && columns >= 1

    fun centerX(column: Int): Float = width - margin - (column + 0.5f) * columnPitch
    fun centerY(row: Int): Float = margin + (row + 0.5f) * rowPitch

    fun tokenAt(page: VerticalNovelLayout.Page, x: Float, y: Float): VerticalNovelLayout.Token? {
        if (!x.isFinite() || !y.isFinite() || !canLayout) return null
        val columnDistance = width - margin - x
        val rowDistance = y - margin
        if (columnDistance < 0 || rowDistance < 0) return null
        val column = floor(columnDistance / columnPitch).toInt()
        val row = floor(rowDistance / rowPitch).toInt()
        if (column !in 0 until columns || row !in 0 until rows) return null
        return page.columns.getOrNull(column)?.tokens?.getOrNull(row)
            ?.takeUnless { it.orientation == VerticalNovelLayout.Orientation.BREAK }
    }
}
