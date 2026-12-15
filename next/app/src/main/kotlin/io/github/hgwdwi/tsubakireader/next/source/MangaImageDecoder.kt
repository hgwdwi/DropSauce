package io.github.hgwdwi.tsubakireader.next.source

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import java.nio.ByteBuffer
import org.aomedia.avif.android.AvifDecoder

enum class MangaImageFormat {
    BITMAP,
    AVIF,
}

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
    val format: MangaImageFormat = MangaImageFormat.BITMAP,
    internal val bitDepth: Int = 8,
    internal val alphaPresent: Boolean = false,
) {
    /** Stable geometry identity used to invalidate saved tile offsets after image changes. */
    val geometryKey: String
        get() = "$format:${sourceWidth}x${sourceHeight}:sample=$sampleSize:tile=$sourceTileHeight:count=$tileCount"

    fun sourceHeightForTile(tileIndex: Int): Int {
        require(tileIndex in 0 until tileCount)
        val top = tileIndex.toLong() * sourceTileHeight
        return minOf(sourceTileHeight.toLong(), sourceHeight.toLong() - top).toInt()
    }
}

/**
 * Bounded raster decoder shared by the reader and instrumented acceptance tests.
 *
 * JPEG/PNG/WebP use Android's platform bitmap decoders. AVIF uses the bundled libavif
 * decoder, including its native output scaling, so a large source is never first expanded
 * into a full-resolution Android Bitmap. Tall AVIF pages are cropped from one bounded,
 * downsampled intermediate bitmap per requested tile.
 */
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

        inspectAvif(bytes)?.let { return it }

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
        while (maxOf(1, width / sampleSize) > MAX_TILE_WIDTH) {
            sampleSize *= 2
        }
        val decodedWidth = maxOf(1, width / sampleSize)
        val decodedTileHeight = minOf(MAX_TILE_HEIGHT, maxOf(1, MAX_TILE_PIXELS / decodedWidth))
        val sourceTileHeight = maxOf(sampleSize, decodedTileHeight * sampleSize)
        val tileCount = ceilDiv(height, sourceTileHeight)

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
     * Decodes one vertical strip. At most one tile-sized native bitmap is retained
     * by the caller after this method returns.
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
                actual.sourceTileHeight == info.sourceTileHeight &&
                actual.format == info.format
        ) { "图块元数据与图片不匹配" }

        if (info.format == MangaImageFormat.AVIF) {
            return decodeAvifRegion(bytes, info, tileIndex)
        }

        val top = tileIndex.toLong() * info.sourceTileHeight
        val bottom = minOf(info.sourceHeight.toLong(), top + info.sourceTileHeight)
        // sourceTileHeight is a multiple of sampleSize, so exact adjacent regions
        // share aligned boundaries without duplicated overlap rows.
        val decoder = BitmapRegionDecoder.newInstance(bytes, 0, bytes.size, false)
            ?: error("当前图片格式不支持分块解码")
        try {
            val options = BitmapFactory.Options().apply {
                inSampleSize = info.sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            return decoder.decodeRegion(
                Rect(0, top.toInt(), info.sourceWidth, bottom.toInt()),
                options,
            ) ?: error("图块数据已下载，但 Android 区域解码失败")
        } finally {
            decoder.recycle()
        }
    }

    fun decode(bytes: ByteArray): Bitmap {
        val info = inspect(bytes)
        if (info.format == MangaImageFormat.AVIF) {
            return decodeAvif(bytes, info)
        }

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

    private fun inspectAvif(bytes: ByteArray): MangaImageInfo? {
        val encoded = ByteBuffer.wrap(bytes)
        val isAvif = try {
            AvifDecoder.isAvifImage(encoded)
        } catch (_: LinkageError) {
            // A missing optional native library must not break JPEG/PNG/WebP decoding.
            false
        }
        if (!isAvif) return null

        val avif = AvifDecoder.Info()
        require(AvifDecoder.getInfo(ByteBuffer.wrap(bytes), bytes.size, avif)) {
            "AVIF 图片头无效或不受支持"
        }
        val width = avif.width
        val height = avif.height
        require(width > 0 && height > 0) { "AVIF 图片尺寸无效" }
        require(width.toLong() * height.toLong() <= MAX_SOURCE_PIXELS) {
            "AVIF 图片像素总量超过 1.5 亿，已阻止解码以避免内存耗尽"
        }

        var sampleSize = 1
        while (needsDownsampling(width, height, sampleSize)) {
            sampleSize *= 2
        }
        val pixels = width.toLong() * height.toLong()
        val requiresTiling = height > MAX_DECODED_HEIGHT ||
            (height > TILE_THRESHOLD_HEIGHT && pixels > MAX_DECODED_PIXELS)

        if (!requiresTiling) {
            return MangaImageInfo(
                sourceWidth = width,
                sourceHeight = height,
                requiresTiling = false,
                sampleSize = sampleSize,
                sourceTileHeight = height,
                tileCount = 1,
                format = MangaImageFormat.AVIF,
                bitDepth = avif.depth,
                alphaPresent = avif.alphaPresent,
            )
        }

        val decodedWidth = maxOf(1, width / sampleSize)
        val decodedTileHeight = minOf(MAX_TILE_HEIGHT, maxOf(1, MAX_TILE_PIXELS / decodedWidth))
        val sourceTileHeight = maxOf(sampleSize, decodedTileHeight * sampleSize)
        return MangaImageInfo(
            sourceWidth = width,
            sourceHeight = height,
            requiresTiling = true,
            sampleSize = sampleSize,
            sourceTileHeight = sourceTileHeight,
            tileCount = ceilDiv(height, sourceTileHeight),
            format = MangaImageFormat.AVIF,
            bitDepth = avif.depth,
            alphaPresent = avif.alphaPresent,
        )
    }

    /**
     * libavif scales directly into the target Bitmap. Keep the encoded ByteBuffer alive
     * for the duration of the native call and use one decoder thread to avoid saturating
     * the same device that is composing the reader UI.
     */
    private fun decodeAvif(bytes: ByteArray, info: MangaImageInfo): Bitmap {
        val width = maxOf(1, info.sourceWidth / info.sampleSize)
        val height = maxOf(1, info.sourceHeight / info.sampleSize)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val decoded = try {
            AvifDecoder.decode(ByteBuffer.wrap(bytes), bytes.size, bitmap, 1)
        } catch (error: Throwable) {
            bitmap.recycle()
            throw error
        }
        if (!decoded) {
            bitmap.recycle()
            error("AVIF 图片解码失败")
        }
        return bitmap
    }

    private fun decodeAvifRegion(bytes: ByteArray, info: MangaImageInfo, tileIndex: Int): Bitmap {
        val full = decodeAvif(bytes, info)
        try {
            val sourceTop = tileIndex.toLong() * info.sourceTileHeight
            val sourceBottom = minOf(info.sourceHeight.toLong(), sourceTop + info.sourceTileHeight)
            val top = (sourceTop / info.sampleSize).toInt().coerceIn(0, full.height - 1)
            val bottom = ceilDiv(sourceBottom.toInt(), info.sampleSize).coerceIn(top + 1, full.height)
            return Bitmap.createBitmap(full, 0, top, full.width, bottom - top)
        } finally {
            full.recycle()
        }
    }

    private fun needsDownsampling(width: Int, height: Int, sampleSize: Int): Boolean {
        val decodedWidth = maxOf(1, width / sampleSize)
        val decodedHeight = maxOf(1, height / sampleSize)
        val decodedPixels = decodedWidth.toLong() * decodedHeight.toLong()
        return decodedPixels > MAX_DECODED_PIXELS ||
            decodedWidth > MAX_DECODED_WIDTH ||
            decodedHeight > MAX_DECODED_HEIGHT
    }

    private fun ceilDiv(value: Int, divisor: Int): Int =
        ((value.toLong() + divisor - 1L) / divisor).toInt()
}
