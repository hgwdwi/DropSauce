package org.koitharu.kotatsu.legado

/** Conservative power-of-two sampling, using ceil division for non-divisible dimensions. */
internal object IllustrationSampling {
    const val MAX_DECODE_SIDE = 1600
    fun sampleSize(width: Int, height: Int): Int {
        require(width in 1..8192 && height in 1..8192 && width.toLong() * height <= 16_000_000L)
        val side = maxOf(width, height)
        var sample = 1
        while ((side + sample - 1) / sample > MAX_DECODE_SIDE) sample *= 2
        return sample
    }
}
