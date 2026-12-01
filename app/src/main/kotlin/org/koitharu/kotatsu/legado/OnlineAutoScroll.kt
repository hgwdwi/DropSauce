package org.koitharu.kotatsu.legado

/** Screen-independent pacing. Long frame gaps never cause a catch-up jump. */
internal object OnlineAutoScroll {
    const val MIN_SPEED = 10
    const val MAX_SPEED = 100
    const val DEFAULT_SPEED = 35
    const val MAX_FRAME_NANOS = 50_000_000L

    fun normalizeSpeed(speed: Int): Int = speed.coerceIn(MIN_SPEED, MAX_SPEED)

    fun frameDistance(speed: Int, elapsedNanos: Long, density: Float): Float {
        if (!density.isFinite() || density <= 0f) return 0f
        return normalizeSpeed(speed) * density * (elapsedNanos.coerceIn(0L, MAX_FRAME_NANOS) / 1_000_000_000f)
    }

    /** No implicit next chapter or resumption after an interruption. */
    fun eligible(resumed: Boolean, blocked: Boolean, canScrollForward: Boolean): Boolean =
        resumed && !blocked && canScrollForward
}

/** Retain subpixel distance when the native RecyclerView accepts integer pixel steps. */
internal class NativeScrollAccumulator {
    private var carry = 0f

    fun advance(distance: Float): Int {
        if (!distance.isFinite() || distance <= 0f) return 0
        carry += distance
        val step = carry.toInt()
        carry -= step
        return step
    }
}

/** Never hide recovery controls; only collapse the toolbar on an explicit immersive scroll start. */
internal object OnlineImmersiveControls {
    fun visible(immersive: Boolean, revealed: Boolean, recoveryRequired: Boolean): Boolean =
        !immersive || revealed || recoveryRequired

    fun collapseOnStart(immersive: Boolean, starting: Boolean): Boolean = immersive && starting
}

/** Compact controls depend on usable window height, not device orientation. */
internal object OnlineReaderViewport {
    const val COMPACT_HEIGHT_DP = 480f

    fun compact(heightDp: Float): Boolean = heightDp.isFinite() && heightDp >= 0f && heightDp < COMPACT_HEIGHT_DP
}
