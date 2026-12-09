package io.github.hgwdwi.tsubakireader.next.source

import android.graphics.Bitmap
import android.graphics.BitmapFactory

/** Same bounded raster decoder for the UI and instrumented acceptance tests. */
object MangaImageDecoder {
    fun decode(bytes: ByteArray): Bitmap {
        require(bytes.isNotEmpty() && bytes.size <= 20 * 1024 * 1024) {
            "图片为空或超过 20 MiB 限制"
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) {
            "图片数据已下载，但无法读取图片尺寸"
        }
        require(bounds.outWidth.toLong() * bounds.outHeight.toLong() <= 150_000_000L) {
            "图片像素总量超过 1.5 亿，已阻止解码以避免内存耗尽"
        }
        var sampleSize = 1
        while (bounds.outWidth / sampleSize > 2048 || bounds.outHeight / sampleSize > 2048) {
            sampleSize *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            ?: error("图片数据已下载，但 Android 解码失败")
    }
}
