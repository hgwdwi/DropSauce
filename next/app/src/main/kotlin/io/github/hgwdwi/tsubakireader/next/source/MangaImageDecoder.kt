package io.github.hgwdwi.tsubakireader.next.source

import android.graphics.Bitmap
import android.graphics.BitmapFactory

/**
 * Bounded raster decoder shared by the reader and instrumented acceptance tests.
 *
 * Do not cap every image dimension at 2048: that destroys the usable width of tall
 * Webtoon strips. Keep tall images at native resolution while their decoded pixel
 * budget is safe, and downsample only when the total pixel count or an extreme
 * dimension requires it.
 */
object MangaImageDecoder {
    private const val MAX_ENCODED_BYTES = 20 * 1024 * 1024
    private const val MAX_SOURCE_PIXELS = 150_000_000L
    private const val MAX_DECODED_PIXELS = 8_000_000L
    private const val MAX_DECODED_WIDTH = 4096
    private const val MAX_DECODED_HEIGHT = 16_384

    fun decode(bytes: ByteArray): Bitmap {
        require(bytes.isNotEmpty() && bytes.size <= MAX_ENCODED_BYTES) {
            "图片为空或超过 20 MiB 限制"
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) {
            "图片数据已下载，但无法读取图片尺寸"
        }
        require(bounds.outWidth.toLong() * bounds.outHeight.toLong() <= MAX_SOURCE_PIXELS) {
            "图片像素总量超过 1.5 亿，已阻止解码以避免内存耗尽"
        }

        var sampleSize = 1
        while (needsDownsampling(bounds.outWidth, bounds.outHeight, sampleSize)) {
            sampleSize *= 2
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            ?: error("图片数据已下载，但 Android 解码失败")
    }

    private fun needsDownsampling(width: Int, height: Int, sampleSize: Int): Boolean {
        val decodedWidth = maxOf(1, width / sampleSize)
        val decodedHeight = maxOf(1, height / sampleSize)
        val decodedPixels = decodedWidth.toLong() * decodedHeight.toLong()
        return decodedPixels > MAX_DECODED_PIXELS ||
            decodedWidth > MAX_DECODED_WIDTH ||
            decodedHeight > MAX_DECODED_HEIGHT
    }
}
