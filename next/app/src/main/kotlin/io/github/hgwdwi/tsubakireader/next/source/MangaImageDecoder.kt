package io.github.hgwdwi.tsubakireader.next.source

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect

/**
 * Metadata for a bounded region-decoded Webtoon image.
 *
 * Source dimensions stay in encoded-image coordinates. Each tile is decoded at
 * [sampleSize], and its pixel allocation is bounded by the decoder's tile budget.
 */
data class MangaImageInfo internal constructor(
    val sourceWidth: Int,
    val sourceHeight: Int,
    val requiresTiling: Boolean,
    val sampleSize: Int,
    val sourceTileHeight: Int,
    val tileCount: Int,
) {
    /** Stable geometry identity used to invalidate saved tile offsets after image changes. */
    val geometryKey: String
        get() = "${sourceWidth}x${sourceHeight}:sample=$sampleSize:tile=$sourceTileHeight:count=$tileCount"

    fun sourceHeightForTile(tileIndex: Int): Int {
        require(tileIndex in 0 until tileCount)
        val top = tileIndex.toLong() * sourceTileHeight
        return minOf(sourceTileHeight.toLong(), sourceHeight.toLong() - top).toInt()
    }
}

/**
 * Bounded raster decoder shared by the reader and instrumented acceptance tests.
 *
 * Normal pages use a bounded full-image decode. Very tall strips are exposed as
 * independently decoded regions so the vertical reader never needs one giant Bitmap.
 */
/** Conservative upper bound: decoders can round odd sampled dimensions up. */
internal fun sampledDimensionUpperBound(dimension: Int, sampleSize: Int): Int {
    require(dimension > 0 && sampleSize > 0)
    return (1L + (dimension.toLong() - 1L) / sampleSize).toInt()
}

object MangaImageDecoder {
    private const val MAX_ENCODED_BYTES = 20 * 1024 * 1024
    private const val MAX_SOURCE_PIXELS = 150_000_000L
    private const val MAX_DECODED_PIXELS = 8_000_000L
    private const val MAX_DECODED_WIDTH = 4096
    private const val MAX_DECODED_HEIGHT = 16_384

    private const val TILE_THRESHOLD_HEIGHT = 4096
    private const val MAX_TILE_PIXELS = 2_000_000
    private const val MAX_TILE_WIDTH = 2048
    private const val MAX_TILE_HEIGHT = 2048

    /** Inspects encoded bytes without allocating the full decoded pixel buffer. */
    fun inspect(bytes: ByteArray): MangaImageInfo {
        require(bytes.isNotEmpty() && bytes.size <= MAX_ENCODED_BYTES) {
            "图片为空或超过 20 MiB 限制"
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val width = bounds.outWidth
        val height = bounds.outHeight
        require(width > 0 && height > 0) {
            "图片数据已下载，但无法读取图片尺寸"
        }
        require(width.toLong() * height.toLong() <= MAX_SOURCE_PIXELS) {
            "图片像素总量超过 1.5 亿，已阻止解码以避免内存耗尽"
        }

        val pixels = width.toLong() * height.toLong()
        val requiresTiling = height > MAX_DECODED_HEIGHT ||
            (height > TILE_THRESHOLD_HEIGHT && pixels > MAX_DECODED_PIXELS)

        if (!requiresTiling) {
            return MangaImageInfo(
                sourceWidth = width,
                sourceHeight = height,
                requiresTiling = false,
                sampleSize = 1,
                sourceTileHeight = height,
                tileCount = 1,
            )
        }

        var sampleSize = 1
        while (sampledDimensionUpperBound(width, sampleSize) > MAX_TILE_WIDTH) {
            sampleSize *= 2
        }
        val decodedWidth = sampledDimensionUpperBound(width, sampleSize)
        val decodedTileHeight = minOf(MAX_TILE_HEIGHT, maxOf(1, MAX_TILE_PIXELS / decodedWidth))
        val sourceTileHeight = maxOf(sampleSize, decodedTileHeight * sampleSize)
        val tileCount = ((height.toLong() + sourceTileHeight - 1L) / sourceTileHeight).toInt()

        return MangaImageInfo(
            sourceWidth = width,
            sourceHeight = height,
            requiresTiling = true,
            sampleSize = sampleSize,
            sourceTileHeight = sourceTileHeight,
            tileCount = tileCount,
        )
    }

    /**
     * Decodes one vertical strip. At most one tile-sized native bitmap is allocated
     * for this call; callers should recycle it when the tile leaves composition.
     */
    @Suppress("DEPRECATION")
    fun decodeRegion(bytes: ByteArray, info: MangaImageInfo, tileIndex: Int): Bitmap {
        require(info.requiresTiling) { "当前图片不需要分块解码" }
        require(tileIndex in 0 until info.tileCount) { "图块索引超出范围" }
        // Validate the byte limit and dimensions again at the decoder boundary.
        val actual = inspect(bytes)
        require(
            actual.sourceWidth == info.sourceWidth &&
                actual.sourceHeight == info.sourceHeight &&
                actual.sampleSize == info.sampleSize &&
                actual.sourceTileHeight == info.sourceTileHeight
        ) { "图块元数据与图片不匹配" }

        val top = tileIndex.toLong() * info.sourceTileHeight
        val bottom = minOf(info.sourceHeight.toLong(), top + info.sourceTileHeight)
        // sourceTileHeight is a multiple of sampleSize, so exact adjacent regions
        // share aligned boundaries without duplicated overlap rows.
        val rectTop = top.toInt()
        val rectBottom = bottom.toInt()

        val decoder = BitmapRegionDecoder.newInstance(bytes, 0, bytes.size, false)
            ?: error("当前图片格式不支持分块解码")
        try {
            val options = BitmapFactory.Options().apply {
                inSampleSize = info.sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            return decoder.decodeRegion(
                Rect(0, rectTop, info.sourceWidth, rectBottom),
                options,
            ) ?: error("图块数据已下载，但 Android 区域解码失败")
        } finally {
            decoder.recycle()
        }
    }

    fun decode(bytes: ByteArray): Bitmap {
        val info = inspect(bytes)
        var sampleSize = 1
        while (needsDownsampling(info.sourceWidth, info.sourceHeight, sampleSize)) {
            sampleSize *= 2
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            ?: error("图片数据已下载，但 Android 解码失败")
    }

    private fun needsDownsampling(width: Int, height: Int, sampleSize: Int): Boolean {
        val decodedWidth = sampledDimensionUpperBound(width, sampleSize)
        val decodedHeight = sampledDimensionUpperBound(height, sampleSize)
        val decodedPixels = decodedWidth.toLong() * decodedHeight.toLong()
        return decodedPixels > MAX_DECODED_PIXELS ||
            decodedWidth > MAX_DECODED_WIDTH ||
            decodedHeight > MAX_DECODED_HEIGHT
    }
}
