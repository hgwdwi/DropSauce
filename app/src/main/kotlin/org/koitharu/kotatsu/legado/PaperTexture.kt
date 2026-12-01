package org.koitharu.kotatsu.legado

/** Deterministic, tiny repeat tile. No external images or random per-frame work. */
internal object PaperTexture {
    const val SIZE = 64
    const val MAX_MODE = 4

    fun normalize(mode: Int): Int = mode.coerceIn(0, MAX_MODE)

    fun tile(mode: Int, lightInk: Boolean): IntArray {
        val style = normalize(mode)
        val ink = if (lightInk) 0xFFFFFF else 0
        val fiber = style >= 3
        val maximum = if (style == 2 || style == 4) 20 else 10
        return IntArray(SIZE * SIZE) { index ->
            if (style == 0) 0 else {
                val x = index % SIZE
                val y = index / SIZE
                val seed = if (fiber && y % 5 == 0) (x / 4) + y * SIZE else index
                val hash = (seed * 1103515245 + 12345) ushr 16
                val alpha = hash % (maximum + 1)
                (alpha shl 24) or ink
            }
        }
    }
}
