package io.github.hgwdwi.tsubakireader.next.source

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import java.nio.ByteBuffer
import org.aomedia.avif.android.AvifDecoder
import org.koitharu.kotatsu.core.image.JxlDecoder

enum class MangaImageFormat {
    BITMAP,
    AVIF,
    JXL,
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
) {
    /** Stable geometry identity used to invalidate saved tile offsets after image changes. */
    val geometryKey: String
        get() = if (format == MangaImageFormat.BITMAP) {
            "${sourceWidth}x${sourceHeight}:sample=$sampleSize:tile=$sourceTileHeight:count=$tileCount"
        } else {
            "$format:${sourceWidth}x${sourceHeight}:sample=$sampleSize:tile=$sourceTileHeight:count=$tileCount"
        }

    fun sourceHeightForTile(tileIndex: Int): Int {
        require(tileIndex in 0 until tileCount)
        val top = tileIndex.toLong() * sourceTileHeight
        return minOf(sourceTileHeight.toLong(), sourceHeight.toLong() - top).toInt()
    }
}

/**
 * Bounded raster decoder shared by the reader and instrumented acceptance tests.
 *
 * JPEG/PNG/WebP use Android's platform bitmap decoders. AVIF uses libavif's native scaling;
 * JPEG XL uses libjxl scanline callbacks to write sampled pixels directly into a bounded
 * Android Bitmap. Neither format requires a full-resolution Android output buffer.
 * Platform-supported raster formats retain the existing region-tile path.
 */
object MangaImageDecoder {
    private const val MAX_ENCODED_BYTES = 20 * 1024 * 1024
    private const val MAX_SOURCE_PIXELS = 150_000_000L
    // libavif's libyuv scaler currently refuses source dimensions above 16384.
    // For those rare tall/wide pages, decode at native size only under this tighter
    // cap, then downsample the Android bitmap once the native conversion completes.
    private const val MAX_AVIF_UNSCALED_PIXELS = 24_000_000L
    private const val MAX_AVIF_UNSCALED_DIMENSION = 32_768
    private const val MAX_AVIF_NATIVE_SCALE_DIMENSION = 16_384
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

        inspectJxl(bytes)?.let { return it }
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

        require(info.format == MangaImageFormat.BITMAP) {
            "${info.format} 图片使用原生缩放解码，不需要区域分块"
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
        when (info.format) {
            MangaImageFormat.AVIF -> return decodeAvif(bytes, info)
            MangaImageFormat.JXL -> return decodeJxl(bytes, info)
            MangaImageFormat.BITMAP -> Unit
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

    private fun inspectJxl(bytes: ByteArray): MangaImageInfo? {
        if (!looksLikeJxl(bytes)) return null
        val bounds = JxlDecoder.decodeBounds(bytes)
            ?: error("JXL 图片头无效或不受支持")
        require(bounds.size >= 2) { "JXL 图片尺寸信息无效" }
        val width = bounds[0]
        val height = bounds[1]
        require(width > 0 && height > 0) { "JXL 图片尺寸无效" }
        require(width.toLong() * height.toLong() <= MAX_SOURCE_PIXELS) {
            "JXL 图片像素总量超过 1.5 亿，已阻止解码以避免内存耗尽"
        }

        var sampleSize = 1
        while (needsDownsampling(width, height, sampleSize)) {
            sampleSize *= 2
        }
        return MangaImageInfo(
            sourceWidth = width,
            sourceHeight = height,
            requiresTiling = false,
            sampleSize = sampleSize,
            sourceTileHeight = height,
            tileCount = 1,
            format = MangaImageFormat.JXL,
        )
    }

    private fun decodeJxl(bytes: ByteArray, info: MangaImageInfo): Bitmap {
        val bitmap = JxlDecoder.decodeScaled(bytes, info.sampleSize)
            ?: error("JXL 图片解码失败")
        val expectedWidth = ceilDiv(info.sourceWidth, info.sampleSize)
        val expectedHeight = ceilDiv(info.sourceHeight, info.sampleSize)
        if (bitmap.width != expectedWidth || bitmap.height != expectedHeight) {
            bitmap.recycle()
            error("JXL 解码尺寸与预检结果不一致")
        }
        return bitmap
    }

    private fun looksLikeJxl(bytes: ByteArray): Boolean {
        // Bare JPEG XL codestream signature: FF 0A.
        if (bytes.size >= 2 &&
            (bytes[0].toInt() and 0xFF) == 0xFF &&
            (bytes[1].toInt() and 0xFF) == 0x0A
        ) return true

        // JPEG XL container signature box: 00 00 00 0C "JXL " 0D 0A 87 0A.
        return bytes.size >= 12 &&
            bytes[0] == 0.toByte() &&
            bytes[1] == 0.toByte() &&
            bytes[2] == 0.toByte() &&
            bytes[3] == 12.toByte() &&
            bytes[4] == 'J'.code.toByte() &&
            bytes[5] == 'X'.code.toByte() &&
            bytes[6] == 'L'.code.toByte() &&
            bytes[7] == ' '.code.toByte() &&
            bytes[8] == 13.toByte() &&
            bytes[9] == 10.toByte() &&
            (bytes[10].toInt() and 0xFF) == 0x87 &&
            (bytes[11].toInt() and 0xFF) == 0x0A
    }

    private fun inspectAvif(bytes: ByteArray): MangaImageInfo? {
        if (!looksLikeAvif(bytes)) return null
        // libavif JNI reads GetDirectBufferAddress; ByteBuffer.wrap() is heap-backed
        // and would pass a null address to the native decoder.
        val encoded = directBuffer(bytes)
        val avif = AvifDecoder.Info()
        val hasInfo = try {
            AvifDecoder.getInfo(encoded, bytes.size, avif)
        } catch (_: LinkageError) {
            // A missing optional native library must not break JPEG/PNG/WebP decoding.
            false
        }
        if (!hasInfo) return null
        val width = avif.width
        val height = avif.height
        require(width > 0 && height > 0) { "AVIF 图片尺寸无效" }
        val sourcePixels = width.toLong() * height.toLong()
        require(sourcePixels <= MAX_SOURCE_PIXELS) {
            "AVIF 图片像素总量超过 1.5 亿，已阻止解码以避免内存耗尽"
        }
        if (width > MAX_AVIF_NATIVE_SCALE_DIMENSION || height > MAX_AVIF_NATIVE_SCALE_DIMENSION) {
            require(
                width <= MAX_AVIF_UNSCALED_DIMENSION &&
                    height <= MAX_AVIF_UNSCALED_DIMENSION &&
                    sourcePixels <= MAX_AVIF_UNSCALED_PIXELS
            ) {
                "超长 AVIF 超出安全回退预算（最多 2400 万像素且单边不超过 32768）"
            }
        }

        var sampleSize = 1
        while (needsDownsampling(width, height, sampleSize)) {
            sampleSize *= 2
        }
        // libavif can scale directly into the destination Bitmap. Keep AVIF as one
        // bounded bitmap rather than re-decoding the whole encoded image once per tile.
        return MangaImageInfo(
            sourceWidth = width,
            sourceHeight = height,
            requiresTiling = false,
            sampleSize = sampleSize,
            sourceTileHeight = height,
            tileCount = 1,
            format = MangaImageFormat.AVIF,
        )
    }

    /**
     * libavif scales directly into the target Bitmap. Its bundled libyuv scaler
     * currently rejects source dimensions above 16384, so those rare long pages
     * decode once at native size under the stricter 24 MP cap and are then filtered
     * down to the normal reader budget. Keep the encoded direct buffer alive for JNI.
     */
    private fun decodeAvif(bytes: ByteArray, info: MangaImageInfo): Bitmap {
        val needsNativeSizeFallback =
            info.sourceWidth > MAX_AVIF_NATIVE_SCALE_DIMENSION ||
                info.sourceHeight > MAX_AVIF_NATIVE_SCALE_DIMENSION
        val nativeSampleSize = if (needsNativeSizeFallback) 1 else info.sampleSize
        val nativeWidth = maxOf(1, info.sourceWidth / nativeSampleSize)
        val nativeHeight = maxOf(1, info.sourceHeight / nativeSampleSize)
        val bitmap = Bitmap.createBitmap(nativeWidth, nativeHeight, Bitmap.Config.ARGB_8888)
        try {
            val decoded = AvifDecoder.decode(directBuffer(bytes), bytes.size, bitmap, 1)
            if (!decoded) error("AVIF 图片解码失败")

            if (!needsNativeSizeFallback || info.sampleSize == 1) return bitmap
            val outputWidth = maxOf(1, info.sourceWidth / info.sampleSize)
            val outputHeight = maxOf(1, info.sourceHeight / info.sampleSize)
            val scaled = Bitmap.createScaledBitmap(bitmap, outputWidth, outputHeight, true)
            if (scaled !== bitmap) bitmap.recycle()
            return scaled
        } catch (error: Throwable) {
            if (!bitmap.isRecycled) bitmap.recycle()
            throw error
        }
    }

    private fun looksLikeAvif(bytes: ByteArray): Boolean {
        if (bytes.size < 16 ||
            bytes[4] != 'f'.code.toByte() ||
            bytes[5] != 't'.code.toByte() ||
            bytes[6] != 'y'.code.toByte() ||
            bytes[7] != 'p'.code.toByte()
        ) return false
        val limit = minOf(bytes.size - 3, 64)
        for (index in 8 until limit) {
            val brand = bytes[index] == 'a'.code.toByte() &&
                bytes[index + 1] == 'v'.code.toByte() &&
                bytes[index + 2] == 'i'.code.toByte() &&
                (bytes[index + 3] == 'f'.code.toByte() || bytes[index + 3] == 's'.code.toByte())
            if (brand) return true
        }
        return false
    }

    private fun directBuffer(bytes: ByteArray): ByteBuffer =
        ByteBuffer.allocateDirect(bytes.size).apply {
            put(bytes)
            flip()
        }

    private fun needsDownsampling(width: Int, height: Int, sampleSize: Int): Boolean {
        val decodedWidth = ceilDiv(width, sampleSize)
        val decodedHeight = ceilDiv(height, sampleSize)
        val decodedPixels = decodedWidth.toLong() * decodedHeight.toLong()
        return decodedPixels > MAX_DECODED_PIXELS ||
            decodedWidth > MAX_DECODED_WIDTH ||
            decodedHeight > MAX_DECODED_HEIGHT
    }

    private fun ceilDiv(value: Int, divisor: Int): Int =
        ((value.toLong() + divisor - 1L) / divisor).toInt()
}
