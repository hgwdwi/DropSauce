package io.github.hgwdwi.tsubakireader.next.reader

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.positionChange
import kotlinx.coroutines.withTimeoutOrNull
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

/**
 * Detects a double tap in the Initial pointer pass without consuming pointer changes.
 * This is intentionally non-consuming so [transformable] and parent pagers/lists can
 * still recognize pinch and drag gestures. Any movement consumed by another gesture
 * cancels this recognizer in the Final pass of [waitForUpOrCancellation].
 */
internal suspend fun PointerInputScope.detectDoubleTapWithoutConsuming(
    onDoubleTap: (Offset) -> Unit,
) {
    awaitEachGesture {
        val firstDown = awaitFirstDown(
            requireUnconsumed = false,
            pass = PointerEventPass.Initial,
        )
        val firstUp = waitForUpOrCancellation(PointerEventPass.Initial)
            ?: return@awaitEachGesture
        if ((firstUp.position - firstDown.position).getDistance() > viewConfiguration.touchSlop) {
            return@awaitEachGesture
        }

        val minimumSecondDownTime =
            firstUp.uptimeMillis + viewConfiguration.doubleTapMinTimeMillis
        val secondDown = withTimeoutOrNull(viewConfiguration.doubleTapTimeoutMillis) {
            var candidate = awaitFirstDown(
                requireUnconsumed = false,
                pass = PointerEventPass.Initial,
            )
            while (candidate.uptimeMillis < minimumSecondDownTime) {
                candidate = awaitFirstDown(
                    requireUnconsumed = false,
                    pass = PointerEventPass.Initial,
                )
            }
            candidate
        } ?: return@awaitEachGesture

        // Compose's cross-platform ViewConfiguration does not expose Android's
        // doubleTapSlop; use a conservative multiple of the configured touch slop.
        val doubleTapSlop = viewConfiguration.touchSlop * 8f
        if ((secondDown.position - firstDown.position).getDistance() > doubleTapSlop) {
            return@awaitEachGesture
        }

        val secondUp = waitForUpOrCancellation(PointerEventPass.Initial)
            ?: return@awaitEachGesture
        if ((secondUp.position - secondDown.position).getDistance() >
            viewConfiguration.touchSlop
        ) {
            return@awaitEachGesture
        }

        onDoubleTap(secondUp.position)
    }
}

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
