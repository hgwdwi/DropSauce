package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Test

class IllustrationViewportTest {
    private val fit = IllustrationViewport.Transform()

    @Test fun portraitImageCannotPanIntoHorizontalLetterbox() {
        val result = IllustrationViewport.update(fit, 400, 800, 1000, 800, 2f,
            panX = 900f, panY = -900f)
        assertEquals(0f, result.x, 0.001f)
        assertEquals(-400f, result.y, 0.001f)
    }

    @Test fun focalZoomPreservesPointWhereBoundsAllow() {
        val result = IllustrationViewport.update(fit, 800, 800, 800, 800, 2f, 100f, -50f)
        assertEquals(-100f, result.x, 0.001f)
        assertEquals(50f, result.y, 0.001f)
    }

    @Test fun fitResetAndMaximumScaleClamp() {
        val zoomed = IllustrationViewport.update(fit, 800, 800, 800, 800, 100f, panX = 5000f)
        assertEquals(4f, zoomed.scale, 0.001f)
        assertEquals(1200f, zoomed.x, 0.001f)
        assertEquals(fit, IllustrationViewport.update(zoomed, 800, 800, 800, 800, 1f))
    }

    @Test fun resizedViewportReclampsAndInvalidInputResets() {
        val zoomed = IllustrationViewport.Transform(2f, 400f, 400f)
        val resized = IllustrationViewport.update(zoomed, 400, 800, 1200, 600, 2f)
        assertEquals(0f, resized.x, 0.001f)
        assertEquals(300f, resized.y, 0.001f)
        assertEquals(fit, IllustrationViewport.update(zoomed, 400, 800, 0, 600, 2f))
        assertEquals(fit, IllustrationViewport.update(zoomed, 400, 800, 600, 600, Float.NaN))
    }
}
