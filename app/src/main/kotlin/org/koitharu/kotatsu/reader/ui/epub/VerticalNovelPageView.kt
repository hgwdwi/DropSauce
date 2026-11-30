package org.koitharu.kotatsu.reader.ui.epub

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs

/**
 * Experimental standalone vertical text renderer. The owner provides one
 * section of plain text and an existing UTF-16 locator. It never writes
 * progress or changes the existing horizontal reader.
 */
internal class VerticalNovelPageView(context: Context) : View(context) {
    private val glyph = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textLocale = java.util.Locale.JAPANESE
    }
    private var section = ""
    private var pages = emptyList<VerticalNovelLayout.Page>()
    private var geometry: VerticalPageGeometry? = null
    private var index = 0
    private var anchor = 0
    private var fontPixels = 20f * resources.displayMetrics.density
    private var foreground = Color.BLACK
    private var background = Color.WHITE
    private var face = Typeface.SERIF
    private var downX = 0f
    private var downY = 0f
    private var multiTouch = false
    private var selectedOffset: Int? = null
    private val swipeThreshold = 56f * resources.displayMetrics.density

    /** Callbacks are user actions only; resize/reflow does not overwrite saved progress. */
    var onPageChanged: ((Int) -> Unit)? = null
    var onOffsetTapped: ((Int) -> Unit)? = null
    val pageCount: Int get() = pages.size
    val pageIndex: Int get() = index
    val visibleOffset: Int get() = pages.getOrNull(index)?.start ?: anchor

    init {
        isClickable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    fun setSection(text: String, offset: Int = 0) {
        require(text.length <= 200_000) { "Vertical layout section too large" }
        section = text
        anchor = offset.coerceIn(0, text.length)
        selectedOffset = null
        reflow()
    }

    fun setAppearance(textSizePx: Float, textColor: Int, pageColor: Int, typeface: Typeface) {
        require(textSizePx.isFinite() && textSizePx in 8f..256f)
        val reflowNeeded = fontPixels != textSizePx
        fontPixels = textSizePx
        foreground = textColor
        background = pageColor
        face = typeface
        if (reflowNeeded) reflow() else invalidate()
    }

    fun nextPage(): Boolean = move(1)
    fun previousPage(): Boolean = move(-1)

    fun showOffset(offset: Int) {
        anchor = offset.coerceIn(0, section.length)
        index = VerticalNovelLayout.pageForOffset(pages, anchor) ?: 0
        updateDescription()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        reflow()
    }

    private fun reflow() {
        val layout = if (width > 0 && height > 0) VerticalPageGeometry(
            width.toFloat(), height.toFloat(), 12f * resources.displayMetrics.density,
            fontPixels * 1.22f, fontPixels * 1.65f,
        ) else null
        geometry = layout
        pages = if (layout?.canLayout == true) VerticalNovelLayout.paginate(section, layout.rows, layout.columns)
            else emptyList()
        index = VerticalNovelLayout.pageForOffset(pages, anchor) ?: 0
        updateDescription()
        invalidate()
    }

    private fun move(delta: Int): Boolean {
        val target = index + delta
        if (target !in pages.indices) return false
        index = target
        anchor = visibleOffset
        selectedOffset = null
        updateDescription()
        invalidate()
        onPageChanged?.invoke(anchor)
        return true
    }

    private fun updateDescription() {
        val page = pages.getOrNull(index)
        // Expose actual page text to TalkBack; per-glyph selection is a later integration task.
        contentDescription = page?.let { section.substring(it.start, it.end) }.orEmpty()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(background)
        val layout = geometry ?: return
        val page = pages.getOrNull(index) ?: return
        glyph.typeface = face
        glyph.color = foreground
        glyph.textSize = fontPixels
        page.columns.forEachIndexed { col, column ->
            column.tokens.forEachIndexed { row, token ->
                if (token.orientation != VerticalNovelLayout.Orientation.BREAK) {
                    drawToken(canvas, token, layout.centerX(col), layout.centerY(row))
                }
            }
        }
    }

    private fun drawToken(canvas: Canvas, token: VerticalNovelLayout.Token, x: Float, y: Float) {
        val save = canvas.save()
        canvas.translate(x, y)
        glyph.textSize = fontPixels
        var value = token.display
        when (token.orientation) {
            VerticalNovelLayout.Orientation.ROTATED -> canvas.rotate(90f)
            VerticalNovelLayout.Orientation.TATE_CHU_YOKO -> {
                val measured = glyph.measureText(value)
                if (measured > fontPixels && measured > 0f) glyph.textSize *= fontPixels / measured
            }
            VerticalNovelLayout.Orientation.VERTICAL_PUNCTUATION -> {
                if (!glyph.hasGlyph(value)) {
                    value = token.source
                    // Comma and stop stay upright; other punctuation uses a rotated fallback.
                    if (value == "、" || value == "。" || value == "，") {
                        canvas.translate(fontPixels * 0.23f, -fontPixels * 0.23f)
                    } else canvas.rotate(90f)
                }
            }
            else -> Unit
        }
        val baseline = -(glyph.ascent() + glyph.descent()) / 2f
        canvas.drawText(value, 0f, baseline, glyph)
        canvas.restoreToCount(save)
    }

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onSingleTapUp(e: MotionEvent): Boolean {
            if (multiTouch) return false
            val page = pages.getOrNull(index) ?: return false
            val token = geometry?.tokenAt(page, e.x, e.y) ?: return false
            selectedOffset = token.start
            performClick()
            return true
        }
    })

    override fun performClick(): Boolean {
        super.performClick()
        selectedOffset?.let { onOffsetTapped?.invoke(it) }
        selectedOffset = null
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                multiTouch = false
                downX = event.x
                downY = event.y
            }
            MotionEvent.ACTION_POINTER_DOWN -> multiTouch = true
            MotionEvent.ACTION_CANCEL -> {
                multiTouch = true
                selectedOffset = null
            }
            MotionEvent.ACTION_UP -> {
                val dx = event.x - downX
                val dy = event.y - downY
                if (!multiTouch && abs(dx) >= swipeThreshold && abs(dx) > abs(dy) * 1.5f) {
                    // Japanese right-to-left reading: swipe right to advance.
                    move(if (dx > 0) 1 else -1)
                    val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                    gestures.onTouchEvent(cancel)
                    cancel.recycle()
                    return true
                }
            }
        }
        gestures.onTouchEvent(event)
        return true
    }
}
