package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Test

class OnlineNovelTapNavigationTest {
    @Test fun mapsZonesAtActualTextWidth() {
        assertEquals(OnlineNovelTapNavigation.Action.BACK, OnlineNovelTapNavigation.action(10f, 400))
        assertEquals(OnlineNovelTapNavigation.Action.CENTER, OnlineNovelTapNavigation.action(120f, 400))
        assertEquals(OnlineNovelTapNavigation.Action.CENTER, OnlineNovelTapNavigation.action(280f, 400))
        assertEquals(OnlineNovelTapNavigation.Action.FORWARD, OnlineNovelTapNavigation.action(390f, 400))
    }
    @Test fun invalidCoordinatesDoNotNavigate() {
        for (x in listOf(-1f, 401f, Float.NaN, Float.POSITIVE_INFINITY)) {
            assertEquals(OnlineNovelTapNavigation.Action.NONE, OnlineNovelTapNavigation.action(x, 400))
        }
        assertEquals(OnlineNovelTapNavigation.Action.NONE, OnlineNovelTapNavigation.action(0f, 0))
    }
    @Test fun scrollStepUsesViewportAndNeverReturnsChapterAction() {
        assertEquals(-800f, OnlineNovelTapNavigation.distance(OnlineNovelTapNavigation.Action.BACK, 1000), .001f)
        assertEquals(800f, OnlineNovelTapNavigation.distance(OnlineNovelTapNavigation.Action.FORWARD, 1000), .001f)
        assertEquals(0f, OnlineNovelTapNavigation.distance(OnlineNovelTapNavigation.Action.CENTER, 1000), .001f)
        assertEquals(0f, OnlineNovelTapNavigation.distance(OnlineNovelTapNavigation.Action.FORWARD, -1), .001f)
    }
}
