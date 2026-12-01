package org.koitharu.kotatsu.reader.ui.epub

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import org.koitharu.kotatsu.legado.PaperTextureRenderer
import org.koitharu.kotatsu.legado.WallpaperPlacement
import org.koitharu.kotatsu.legado.WallpaperEffect
import kotlin.math.roundToInt

/** Draw the paper color first, then a fixed, cropped, low-opacity image. */
internal class EpubWallpaperDrawable : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val destination = RectF()
    var paperColor: Int = android.graphics.Color.WHITE
        private set
    private var image: Bitmap? = null
    private var imageAlpha = 0
    private var imageFilter: ColorFilter? = null
    private var placement = WallpaperPlacement()
    private val texture = PaperTextureRenderer()
    private var textureMode = 0

    fun update(background: Int, bitmap: Bitmap?, opacity: Int, placement: WallpaperPlacement = WallpaperPlacement(), allowEnhanced: Boolean = false, paperTexture: Int = 0) {
        textureMode = paperTexture
        this.placement = placement.normalized()
        paperColor = background
        image = bitmap
        imageAlpha = (this.placement.effectiveOpacity(opacity, allowEnhanced) * 255f).roundToInt()
        imageFilter = if (this.placement.effect == WallpaperEffect.ORIGINAL) null
        else ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(this@EpubWallpaperDrawable.placement.effect.saturation) })
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        paint.colorFilter = null
        paint.color = paperColor
        paint.alpha = 255
        canvas.drawRect(bounds, paint)
        if (bounds.isEmpty) return
        val bitmap = image
        if (bitmap != null && imageAlpha > 0) {
            val rect = placement.destination(bitmap.width, bitmap.height, bounds.width().toFloat(), bounds.height().toFloat())
            val x = bounds.left + rect.left
            val y = bounds.top + rect.top
            destination.set(x, y, x + rect.width, y + rect.height)
            paint.alpha = imageAlpha
            paint.colorFilter = imageFilter
            val save = canvas.save()
            canvas.clipRect(bounds)
            canvas.drawBitmap(bitmap, null, destination, paint)
            canvas.restoreToCount(save)
        }
        texture.draw(canvas, bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(),
            bounds.bottom.toFloat(), textureMode, paperColor)
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Suppress("DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.OPAQUE
}
