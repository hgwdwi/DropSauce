package org.koitharu.kotatsu.legado

/** Text-only tap navigation; scrolling never advances to another chapter. */
internal object OnlineNovelTapNavigation {
    enum class Action { BACK, CENTER, FORWARD, NONE }

    fun action(x: Float, width: Int): Action {
        if (width <= 0 || !x.isFinite() || x < 0f || x > width) return Action.NONE
        val fraction = x / width
        return when {
            fraction < 0.3f -> Action.BACK
            fraction > 0.7f -> Action.FORWARD
            else -> Action.CENTER
        }
    }

    fun distance(action: Action, viewportHeight: Int): Float {
        val step = viewportHeight.coerceAtLeast(0) * 0.8f
        return when (action) {
            Action.BACK -> -step
            Action.FORWARD -> step
            else -> 0f
        }
    }
}
