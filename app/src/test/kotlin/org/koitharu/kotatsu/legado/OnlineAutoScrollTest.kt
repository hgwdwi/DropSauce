package org.koitharu.kotatsu.legado

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineAutoScrollTest {
    @Test
    fun speedAndDensity() {
        assertEquals(10, OnlineAutoScroll.normalizeSpeed(-5))
        assertEquals(100, OnlineAutoScroll.normalizeSpeed(150))
        assertEquals(2f, OnlineAutoScroll.frameDistance(50, 20_000_000L, 2f), 0.0001f)
    }

    @Test
    fun longFrameIsClampedAndInvalidInputDoesNotMove() {
        assertEquals(5f, OnlineAutoScroll.frameDistance(100, 1_000_000_000L, 1f), 0.0001f)
        assertEquals(0f, OnlineAutoScroll.frameDistance(50, -1L, 1f), 0f)
        assertEquals(0f, OnlineAutoScroll.frameDistance(50, 20_000_000L, Float.NaN), 0f)
    }

    @Test
    fun stopsWhenBackgroundedBlockedOrAtEnd() {
        assertTrue(OnlineAutoScroll.eligible(true, false, true))
        assertFalse(OnlineAutoScroll.eligible(false, false, true))
        assertFalse(OnlineAutoScroll.eligible(true, true, true))
        assertFalse(OnlineAutoScroll.eligible(true, false, false))
    }
    @Test
    fun immersiveControlsRemainAvailableForRecovery() {
        assertTrue(OnlineImmersiveControls.visible(false, false, false))
        assertTrue(OnlineImmersiveControls.visible(true, true, false))
        assertTrue(OnlineImmersiveControls.visible(true, false, true))
        assertFalse(OnlineImmersiveControls.visible(true, false, false))
    }

    @Test
    fun collapseOnlyOnExplicitImmersiveStart() {
        assertTrue(OnlineImmersiveControls.collapseOnStart(true, true))
        assertFalse(OnlineImmersiveControls.collapseOnStart(true, false))
        assertFalse(OnlineImmersiveControls.collapseOnStart(false, true))
        assertFalse(OnlineImmersiveControls.collapseOnStart(false, false))
    }
}
