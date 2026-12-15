package io.github.hgwdwi.tsubakireader.next.reader

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderImageTransformTest {

    @Test
    fun pinchKeepsTheImagePointUnderTheCentroidStationary() {
        val result = updateReaderImageTransform(
            currentScale = 1f,
            currentTranslation = Offset.Zero,
            centroid = Offset(100f, 200f),
            zoomChange = 2f,
            panChange = Offset.Zero,
            viewport = Size(400f, 800f),
            source = Size(400f, 800f),
        )

        assertEquals(2f, result.scale, 0.0001f)
        assertEquals(Offset(100f, 200f), result.translation)
    }

    @Test
    fun panIsClampedToTheFittedImageBounds() {
        val result = updateReaderImageTransform(
            currentScale = 2f,
            currentTranslation = Offset.Zero,
            centroid = Offset(200f, 400f),
            zoomChange = 1f,
            panChange = Offset(999f, -999f),
            viewport = Size(400f, 800f),
            source = Size(1600f, 2400f),
        )

        assertEquals(Offset(200f, -200f), result.translation)
    }

    @Test
    fun letterboxedAxisCannotBePannedIntoBlankSpace() {
        val result = updateReaderImageTransform(
            currentScale = 2f,
            currentTranslation = Offset.Zero,
            centroid = Offset(200f, 400f),
            zoomChange = 1f,
            panChange = Offset(120f, 120f),
            viewport = Size(400f, 800f),
            source = Size(1600f, 800f),
        )

        assertEquals(Offset(120f, 0f), result.translation)
    }

    @Test
    fun zoomingBackToOneResetsTranslation() {
        val result = updateReaderImageTransform(
            currentScale = 2f,
            currentTranslation = Offset(80f, -40f),
            centroid = Offset(200f, 400f),
            zoomChange = 0.4f,
            panChange = Offset.Zero,
            viewport = Size(400f, 800f),
            source = Size(400f, 800f),
        )

        assertEquals(1f, result.scale, 0.0001f)
        assertEquals(Offset.Zero, result.translation)
    }

    @Test
    fun doubleTapZoomKeepsTheTappedImagePointUnderTheSameScreenPoint() {
        val tap = Offset(100f, 200f)
        val result = toggleReaderDoubleTapZoom(
            currentScale = 1f,
            currentTranslation = Offset.Zero,
            tapOffset = tap,
            viewport = Size(400f, 800f),
            source = Size(400f, 800f),
        )

        assertEquals(2.5f, result.scale, 0.0001f)
        assertEquals(Offset(150f, 300f), result.translation)
    }

    @Test
    fun secondDoubleTapResetsScaleAndTranslation() {
        val result = toggleReaderDoubleTapZoom(
            currentScale = 2.5f,
            currentTranslation = Offset(150f, 300f),
            tapOffset = Offset(100f, 200f),
            viewport = Size(400f, 800f),
            source = Size(400f, 800f),
        )

        assertEquals(1f, result.scale, 0.0001f)
        assertEquals(Offset.Zero, result.translation)
    }

    @Test
    fun doubleTapZoomClampsToAvailableImageBounds() {
        val result = toggleReaderDoubleTapZoom(
            currentScale = 1f,
            currentTranslation = Offset.Zero,
            tapOffset = Offset(390f, 790f),
            viewport = Size(400f, 800f),
            source = Size(400f, 800f),
            targetScale = 5f,
        )

        assertEquals(5f, result.scale, 0.0001f)
        assertEquals(Offset(-760f, -1560f), result.translation)
    }

    @Test
    fun floatingPointZoomNearOneSnapsToExactReset() {
        val result = updateReaderImageTransform(
            currentScale = 1.0000001f,
            currentTranslation = Offset(0.2f, -0.2f),
            centroid = Offset(200f, 400f),
            zoomChange = 1f,
            panChange = Offset.Zero,
            viewport = Size(400f, 800f),
            source = Size(400f, 800f),
        )

        assertEquals(1f, result.scale, 0f)
        assertEquals(Offset.Zero, result.translation)
    }

    @Test
    fun zoomNeverExceedsFiveTimes() {
        val result = updateReaderImageTransform(
            currentScale = 4f,
            currentTranslation = Offset.Zero,
            centroid = Offset(200f, 400f),
            zoomChange = 3f,
            panChange = Offset.Zero,
            viewport = Size(400f, 800f),
            source = Size(400f, 800f),
        )

        assertEquals(5f, result.scale, 0.0001f)
    }
}
