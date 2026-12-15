package io.github.hgwdwi.tsubakireader.next.reader

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import kotlin.math.min

internal data class ReaderImageTransform(
    val scale: Float = 1f,
    val translation: Offset = Offset.Zero,
)

internal fun toggleReaderDoubleTapZoom(
    currentScale: Float,
    currentTranslation: Offset,
    tapOffset: Offset,
    viewport: Size,
    source: Size,
    targetScale: Float = 2.5f,
): ReaderImageTransform {
    val safeCurrentScale = currentScale.takeIf { it.isFinite() }?.coerceIn(1f, 5f) ?: 1f
    if (safeCurrentScale > 1.001f) return ReaderImageTransform()

    val safeTargetScale = targetScale.takeIf { it.isFinite() }?.coerceIn(1f, 5f) ?: 2.5f
    if (safeTargetScale <= 1f) return ReaderImageTransform()
    return updateReaderImageTransform(
        currentScale = safeCurrentScale,
        currentTranslation = currentTranslation,
        centroid = tapOffset,
        zoomChange = safeTargetScale / safeCurrentScale,
        panChange = Offset.Zero,
        viewport = viewport,
        source = source,
    )
}

internal fun updateReaderImageTransform(
    currentScale: Float,
    currentTranslation: Offset,
    centroid: Offset,
    zoomChange: Float,
    panChange: Offset,
    viewport: Size,
    source: Size,
    maxScale: Float = 5f,
): ReaderImageTransform {
    val safeMaxScale = maxScale.takeIf { it.isFinite() && it >= 1f } ?: 5f
    val safeScale = currentScale.takeIf { it.isFinite() }?.coerceIn(1f, safeMaxScale) ?: 1f
    val safeZoomChange = zoomChange.takeIf { it.isFinite() && it > 0f } ?: 1f
    val nextScale = (safeScale * safeZoomChange).coerceIn(1f, safeMaxScale)
    if (nextScale <= 1f) return ReaderImageTransform()

    if (
        viewport.width <= 0f || viewport.height <= 0f ||
        source.width <= 0f || source.height <= 0f ||
        !viewport.width.isFinite() || !viewport.height.isFinite() ||
        !source.width.isFinite() || !source.height.isFinite()
    ) {
        return ReaderImageTransform(nextScale, Offset.Zero)
    }

    // Keep the image point under the pinch centroid stationary while scaling.
    val focalPoint = Offset(
        centroid.x - viewport.width / 2f,
        centroid.y - viewport.height / 2f,
    )
    val scaleFactor = nextScale / safeScale
    val scaledTranslation = focalPoint + (currentTranslation - focalPoint) * scaleFactor
    val requestedTranslation = scaledTranslation + panChange

    // ContentScale.Fit may leave letterboxing on one axis. Clamp against the actual
    // fitted image bounds rather than the full viewport to prevent blank-edge panning.
    val fitScale = min(viewport.width / source.width, viewport.height / source.height)
    val renderedWidth = source.width * fitScale * nextScale
    val renderedHeight = source.height * fitScale * nextScale
    val maxX = ((renderedWidth - viewport.width) / 2f).coerceAtLeast(0f)
    val maxY = ((renderedHeight - viewport.height) / 2f).coerceAtLeast(0f)

    return ReaderImageTransform(
        scale = nextScale,
        translation = Offset(
            x = requestedTranslation.x.coerceIn(-maxX, maxX),
            y = requestedTranslation.y.coerceIn(-maxY, maxY),
        ),
    )
}
