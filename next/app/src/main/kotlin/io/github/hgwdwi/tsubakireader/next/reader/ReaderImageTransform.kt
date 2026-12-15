package io.github.hgwdwi.tsubakireader.next.reader

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.positionChange
import kotlin.math.min

internal data class ReaderImageTransform(
    val scale: Float = 1f,
    val translation: Offset = Offset.Zero,
)

/**
 * Detects reader transforms without stealing one-finger scrolling at 1×.
 * Two-finger gestures always control zoom; one-finger movement pans only after
 * the page is zoomed in. This is required for vertical and Webtoon LazyColumns.
 */
internal suspend fun PointerInputScope.detectReaderImageTransformGestures(
    currentScale: () -> Float,
    currentTranslation: () -> Offset,
    viewport: () -> Size,
    source: () -> Size,
    onTransform: (Float, Offset) -> Unit,
) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var scale = currentScale()
        var translation = currentTranslation()

        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val pressed = event.changes.filter { it.pressed }
            val pointerCountChanged = event.changes.any { it.pressed != it.previousPressed }
            when {
                pressed.size >= 2 && !pointerCountChanged -> {
                    val currentCentroid = pressed.fold(Offset.Zero) { total, change ->
                        total + change.position
                    } / pressed.size.toFloat()
                    val previousCentroid = pressed.fold(Offset.Zero) { total, change ->
                        total + change.previousPosition
                    } / pressed.size.toFloat()
                    val currentSpan = pressed.fold(0f) { total, change ->
                        total + (change.position - currentCentroid).getDistance()
                    } / pressed.size
                    val previousSpan = pressed.fold(0f) { total, change ->
                        total + (change.previousPosition - previousCentroid).getDistance()
                    } / pressed.size
                    val zoomChange = if (previousSpan > 0f) currentSpan / previousSpan else 1f
                    val panChange = currentCentroid - previousCentroid
                    if (zoomChange != 1f || panChange != Offset.Zero) {
                        val next = updateReaderImageTransform(
                            currentScale = scale,
                            currentTranslation = translation,
                            centroid = currentCentroid,
                            zoomChange = zoomChange,
                            panChange = panChange,
                            viewport = viewport(),
                            source = source(),
                        )
                        scale = next.scale
                        translation = next.translation
                        onTransform(scale, translation)
                        event.changes.forEach { if (it.pressed) it.consume() }
                    }
                }
                pressed.size == 1 && !pointerCountChanged && scale > 1.001f -> {
                    val change = pressed.single()
                    val panChange = change.positionChange()
                    if (panChange != Offset.Zero) {
                        val next = updateReaderImageTransform(
                            currentScale = scale,
                            currentTranslation = translation,
                            centroid = change.position,
                            zoomChange = 1f,
                            panChange = panChange,
                            viewport = viewport(),
                            source = source(),
                        )
                        scale = next.scale
                        translation = next.translation
                        onTransform(scale, translation)
                        change.consume()
                    }
                }
                // At 1×, a single pointer is deliberately left unconsumed so the
                // containing vertical reader can perform its normal scroll gesture.
            }
        } while (event.changes.any { it.pressed })
    }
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
    if (nextScale <= 1.01f) return ReaderImageTransform()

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
