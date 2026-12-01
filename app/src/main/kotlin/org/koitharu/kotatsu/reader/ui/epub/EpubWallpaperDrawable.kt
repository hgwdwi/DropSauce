package org.koitharu.kotatsu.reader.ui.epub

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import kotlin.math.max

/** Draw the paper color first, then a fixed, cropped, low-opacity image. */
internal class EpubWallpaperDrawable : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val destination = RectF()
    var paperColor: Int = android.graphics.Color.WHITE
        private set
    private var image: Bitmap? = null
    private var percent = 0

    fun update(background: Int, bitmap: Bitmap?, opacity: Int) {
        paperColor = background
        image = bitmap
        percent = opacity.coerceIn(0, 15)
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        paint.color = paperColor
        paint.alpha = 255
        canvas.drawRect(bounds, paint)
        val bitmap = image ?: return
        if (percent == 0 || bounds.isEmpty) return
        val scale = max(bounds.width().toFloat() / bitmap.width, bounds.height().toFloat() / bitmap.height)
        val w = bitmap.width * scale
        val h = bitmap.height * scale
        val x = bounds.exactCenterX() - w / 2f
        val y = bounds.exactCenterY() - h / 2f
        destination.set(x, y, x + w, y + h)
        paint.alpha = (percent * 255 + 50) / 100
        val save = canvas.save()
        canvas.clipRect(bounds)
        canvas.drawBitmap(bitmap, null, destination, paint)
        canvas.restoreToCount(save)
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Suppress("DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.OPAQUE
}
