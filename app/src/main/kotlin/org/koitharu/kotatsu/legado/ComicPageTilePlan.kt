package org.koitharu.kotatsu.legado

/** Source-coordinate rectangle for one independently decoded vertical strip tile. */
internal data class ComicPageTile(
    val index: Int,
    val top: Int,
    val bottom: Int,
) {
    val height: Int get() = bottom - top
}

/**
 * Keeps each decoded tile within 2048 x 1024 pixels. Region coordinates remain in the
 * original encoded image, while sampleSize is a power of two applied by BitmapRegionDecoder.
 */
internal data class ComicPageTilePlan(
    val imageWidth: Int,
    val imageHeight: Int,
    val sampleSize: Int,
    val tileHeight: Int,
    val tiles: List<ComicPageTile>,
) {
    val decodedWidth: Int get() = ceilDiv(imageWidth, sampleSize)

    companion object {
        const val MAX_TILE_WIDTH = 2048
        const val MAX_TILE_HEIGHT = 1024
        const val MAX_TILES = 64
        const val MAX_TILE_PIXELS = MAX_TILE_WIDTH * MAX_TILE_HEIGHT

        fun isLongStrip(width: Int, height: Int): Boolean =
            width > 0 && height > 8192 && height.toLong() >= width.toLong() * 3L

        fun sampleSizeForFit(width: Int, height: Int, maxSide: Int): Int {
            require(width > 0 && height > 0 && maxSide in 1..4096)
            var sample = 1
            while (ceilDiv(maxOf(width, height), sample) > maxSide) {
                sample *= 2
            }
            return sample
        }

        fun create(width: Int, height: Int): ComicPageTilePlan {
            require(width in 1..ComicPageAsset.MAX_WIDTH &&
                height in 1..ComicPageAsset.MAX_HEIGHT &&
                width.toLong() * height.toLong() <= ComicPageAsset.MAX_PIXELS) {
                "Comic page dimensions exceed the safe region-decoding limits"
            }
            var sample = 1
            while (ceilDiv(width, sample) > MAX_TILE_WIDTH) sample *= 2
            val tileHeight = MAX_TILE_HEIGHT * sample
            val count = ceilDiv(height, tileHeight)
            require(count in 1..MAX_TILES) { "Comic strip requires too many tiles" }
            val tiles = (0 until count).map { index ->
                val top = index * tileHeight
                ComicPageTile(index, top, minOf(height, top + tileHeight))
            }
            require(tiles.first().top == 0 && tiles.last().bottom == height)
            require(tiles.zipWithNext().all { (a, b) -> a.bottom == b.top })
            return ComicPageTilePlan(width, height, sample, tileHeight, tiles)
        }

        private fun ceilDiv(value: Int, divisor: Int): Int =
            (value + divisor - 1) / divisor
    }
}
