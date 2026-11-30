package org.koitharu.kotatsu.reader.ui.epub

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.Spanned
import android.text.style.ImageSpan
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
    private var rubyRuns = emptyList<VerticalMixedLayout.Ruby>()
    private var imageRuns = emptyList<VerticalMixedLayout.Image>()
    private var illustrations = emptyMap<Int, Drawable>()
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
    var onIllustrationTapped: ((Int) -> Unit)? = null
    var onBoundary: ((Int) -> Unit)? = null
    var onLayoutFailure: (() -> Unit)? = null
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
        rubyRuns = emptyList()
        imageRuns = emptyList()
        illustrations = emptyMap()
        anchor = offset.coerceIn(0, text.length)
        selectedOffset = null
        reflow()
    }

    /** Consume the same spans as the native horizontal reader; no network re-fetch. */
    fun setRichSection(text: Spanned, offset: Int = 0) {
        require(text.length <= 200_000)
        val images = linkedMapOf<Int, Drawable>()
        val runs = text.getSpans(0, text.length, ImageSpan::class.java).mapNotNull { span ->
            val start = text.getSpanStart(span)
            val end = text.getSpanEnd(span)
            val clone = span.drawable.constantState?.newDrawable(resources)?.mutate() ?: return@mapNotNull null
            if (start < 0 || end <= start || clone.intrinsicWidth <= 0 || clone.intrinsicHeight <= 0) return@mapNotNull null
            images[start] = clone
            VerticalMixedLayout.Image(start, end, start)
        }.sortedBy { it.start }
        val annotations = text.getSpans(0, text.length, EpubRubyTagHandler.RubySpan::class.java).mapNotNull { span ->
            val start = text.getSpanStart(span)
            val end = text.getSpanEnd(span)
            if (start < 0 || end <= start || runs.any { it.start < end && it.end > start }) return@mapNotNull null
            VerticalMixedLayout.Ruby(start, end, span.parts.base, span.parts.reading)
        }.sortedBy { it.start }
        section = text.toString()
        rubyRuns = annotations
        imageRuns = runs
        illustrations = images
        anchor = offset.coerceIn(0, section.length)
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

    fun showPage(position: Int) {
        val page = pages.getOrNull(position.coerceIn(0, pages.lastIndex.coerceAtLeast(0))) ?: return
        showOffset(page.start)
        onPageChanged?.invoke(visibleOffset)
    }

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
        pages = try {
            if (layout?.canLayout == true) VerticalMixedLayout.paginate(
                section, rubyRuns, imageRuns, layout.rows, layout.columns,
            ) else emptyList()
        } catch (e: IllegalArgumentException) {
            if (onLayoutFailure == null) throw e
            post { onLayoutFailure?.invoke() }
            emptyList()
        }
        if (layout != null && !layout.canLayout && section.isNotEmpty()) {
            post { if (geometry?.canLayout == false) onLayoutFailure?.invoke() }
        }
        index = VerticalNovelLayout.pageForOffset(pages, anchor) ?: 0
        updateDescription()
        invalidate()
    }

    private fun move(delta: Int): Boolean {
        val target = index + delta
        if (pages.isEmpty()) return false
        if (target !in pages.indices) {
            onBoundary?.invoke(delta)
            return false
        }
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
        contentDescription = if (page?.imageKey != null) context.getString(org.koitharu.kotatsu.R.string.tsubaki_vertical_illustration)
            else page?.let { section.substring(it.start, it.end) }.orEmpty()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(background)
        val layout = geometry ?: return
        val page = pages.getOrNull(index) ?: return
        val image = page.imageKey?.let(illustrations::get)
        if (image != null) {
            val scale = minOf((width - 2 * layout.margin) / image.intrinsicWidth,
                (height - 2 * layout.margin) / image.intrinsicHeight)
            val iw = (image.intrinsicWidth * scale).toInt().coerceAtLeast(1)
            val ih = (image.intrinsicHeight * scale).toInt().coerceAtLeast(1)
            val left = (width - iw) / 2
            val top = (height - ih) / 2
            image.setBounds(left, top, left + iw, top + ih)
            image.draw(canvas)
            return
        }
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
        if (token.reading.isNotBlank()) {
            val parts = VerticalNovelLayout.tokenize(token.reading)
            val size = minOf(fontPixels * 0.42f, fontPixels * 1.18f / parts.size.coerceAtLeast(1))
            glyph.textSize = size
            val start = y - (parts.size - 1) * size / 2f
            val baselineOffset = -(glyph.ascent() + glyph.descent()) / 2f
            parts.forEachIndexed { i, part ->
                canvas.drawText(part.display, x + fontPixels * 0.62f, start + i * size + baselineOffset, glyph)
            }
        }
    }

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onSingleTapUp(e: MotionEvent): Boolean {
            if (multiTouch) return false
            val page = pages.getOrNull(index) ?: return false
            if (page.imageKey != null) {
                val bounds = illustrations[page.imageKey]?.bounds ?: return false
                if (!bounds.contains(e.x.toInt(), e.y.toInt())) return false
                selectedOffset = page.start
            } else {
                val token = geometry?.tokenAt(page, e.x, e.y) ?: return false
                selectedOffset = token.start
            }
            performClick()
            return true
        }
    })

    override fun performClick(): Boolean {
        super.performClick()
        selectedOffset?.let { offset ->
            if (pages.getOrNull(index)?.imageKey != null) onIllustrationTapped?.invoke(offset)
            else onOffsetTapped?.invoke(offset)
        }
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
