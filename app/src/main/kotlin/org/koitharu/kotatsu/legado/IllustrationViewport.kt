package org.koitharu.kotatsu.legado

/** Pure fit-centered transform. Coordinates and fitted bounds are in viewport pixels. */
internal object IllustrationViewport {
    const val MIN_SCALE = 1f
    const val MAX_SCALE = 4f
    data class Transform(val scale: Float = 1f, val x: Float = 0f, val y: Float = 0f)

    fun update(old: Transform, imageWidth: Int, imageHeight: Int,
               viewportWidth: Int, viewportHeight: Int, targetScale: Float,
               anchorX: Float = 0f, anchorY: Float = 0f,
               panX: Float = 0f, panY: Float = 0f): Transform {
        if (imageWidth <= 0 || imageHeight <= 0 || viewportWidth <= 0 || viewportHeight <= 0 ||
            !targetScale.isFinite() || !old.scale.isFinite() || old.scale <= 0f ||
            !old.x.isFinite() || !old.y.isFinite() ||
            !anchorX.isFinite() || !anchorY.isFinite() || !panX.isFinite() || !panY.isFinite())
            return Transform()
        val scale = targetScale.coerceIn(MIN_SCALE, MAX_SCALE)
        val fit = minOf(viewportWidth.toFloat() / imageWidth, viewportHeight.toFloat() / imageHeight)
        val maxX = ((imageWidth * fit * scale - viewportWidth) / 2f).coerceAtLeast(0f)
        val maxY = ((imageHeight * fit * scale - viewportHeight) / 2f).coerceAtLeast(0f)
        val ratio = scale / old.scale
        return Transform(scale,
            ((old.x - anchorX) * ratio + anchorX + panX).coerceIn(-maxX, maxX),
            ((old.y - anchorY) * ratio + anchorY + panY).coerceIn(-maxY, maxY))
    }
}
