package org.koitharu.kotatsu.reader.ui

/** Prefer the side with room, then clamp the preview to the host window. */
internal object ScrubPreviewPlacement {
    data class Vertical(val y: Int, val below: Boolean)

    fun vertical(top: Int, height: Int, sliderTop: Int, sliderHeight: Int,
                 previewHeight: Int, gap: Int): Vertical {
        val bottom = top + height.coerceAtLeast(0)
        val above = sliderTop - gap - previewHeight
        val below = sliderTop + sliderHeight + gap
        val aboveRoom = sliderTop - gap - top
        val belowRoom = bottom - below
        val useBelow = when {
            aboveRoom >= previewHeight && belowRoom >= previewHeight -> belowRoom > aboveRoom
            belowRoom >= previewHeight -> true
            aboveRoom >= previewHeight -> false
            else -> belowRoom > aboveRoom
        }
        val maxY = maxOf(top, bottom - previewHeight)
        return Vertical((if (useBelow) below else above).coerceIn(top, maxY), useBelow)
    }
}
