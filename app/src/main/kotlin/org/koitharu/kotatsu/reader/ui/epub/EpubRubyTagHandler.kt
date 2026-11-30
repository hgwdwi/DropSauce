package org.koitharu.kotatsu.reader.ui.epub

import android.graphics.Canvas
import android.graphics.Paint
import android.text.Editable
import android.text.Html
import android.text.Spanned
import android.text.style.ReplacementSpan
import org.jsoup.nodes.Document
import org.xml.sax.XMLReader
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Draw a simple ruby group as one unbreakable native text span. The original
 * characters (including rt/rp) remain in Editable so existing character locators
 * and selection indices are not renumbered by this presentation change.
 */
internal class EpubRubyTagHandler : Html.TagHandler {
    private data class Group(
        val start: Int,
        val readings: MutableList<RubyTextParts.Range> = ArrayList(),
        val parens: MutableList<RubyTextParts.Range> = ArrayList(),
        var readingStart: Int? = null,
        var parenStart: Int? = null,
        var unsupported: Boolean = false,
    )

    private val stack = ArrayDeque<Group>()

    override fun handleTag(opening: Boolean, tag: String, output: Editable, xmlReader: XMLReader) {
        when (tag.lowercase(java.util.Locale.ROOT)) {
            RUBY -> {
                if (opening) {
                    stack.lastOrNull()?.unsupported = true
                    stack.addLast(Group(output.length, unsupported = stack.isNotEmpty()))
                } else {
                    val group = stack.removeLastOrNull() ?: return
                    if (group.unsupported || group.readingStart != null || group.parenStart != null ||
                        group.readings.size != 1 || output.length <= group.start) return
                    val parts = RubyTextParts.extract(
                        output.subSequence(group.start, output.length).toString(),
                        group.readings.single(), group.parens,
                    ) ?: return
                    output.setSpan(RubySpan(parts), group.start, output.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
            READING, PAREN -> {
                val group = stack.lastOrNull() ?: return
                val offset = output.length - group.start
                if (tag.equals(READING, true)) {
                    if (opening) {
                        if (group.readingStart != null || group.parenStart != null) group.unsupported = true
                        group.readingStart = offset
                    } else {
                        val start = group.readingStart ?: return
                        group.readings.add(RubyTextParts.Range(start, offset))
                        group.readingStart = null
                    }
                } else {
                    if (opening) {
                        if (group.parenStart != null || group.readingStart != null) group.unsupported = true
                        group.parenStart = offset
                    } else {
                        val start = group.parenStart ?: return
                        group.parens.add(RubyTextParts.Range(start, offset))
                        group.parenStart = null
                    }
                }
            }
        }
    }

    private class RubySpan(private val parts: RubyTextParts.Parts) : ReplacementSpan() {
        private fun annotationPaint(paint: Paint) = Paint(paint).apply { textSize = paint.textSize * 0.48f }

        override fun getSize(paint: Paint, text: CharSequence, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
            val small = annotationPaint(paint)
            if (fm != null) {
                val base = paint.fontMetricsInt
                val ruby = small.fontMetricsInt
                val gap = ceil(paint.textSize * 0.08f).toInt()
                val ascent = base.ascent - (ruby.descent - ruby.ascent) - gap
                fm.ascent = min(fm.ascent, ascent)
                fm.top = min(fm.top, ascent + (base.top - base.ascent))
                fm.descent = max(fm.descent, base.descent)
                fm.bottom = max(fm.bottom, base.bottom)
            }
            return ceil(max(paint.measureText(parts.base), small.measureText(parts.reading))).toInt().coerceAtLeast(1)
        }

        override fun draw(canvas: Canvas, text: CharSequence, start: Int, end: Int, x: Float,
            top: Int, y: Int, bottom: Int, paint: Paint) {
            val small = annotationPaint(paint)
            val width = getSize(paint, text, start, end, null)
            canvas.drawText(parts.base, x + (width - paint.measureText(parts.base)) / 2f, y.toFloat(), paint)
            val baseline = y + paint.fontMetrics.ascent - small.fontMetrics.descent - paint.textSize * 0.08f
            canvas.drawText(parts.reading, x + (width - small.measureText(parts.reading)) / 2f, baseline, small)
        }
    }

    companion object {
        private const val RUBY = "tsubakiruby"
        private const val READING = "tsubakirt"
        private const val PAREN = "tsubakirp"

        /** Custom tag names ensure Android's HTML handler delegates to this handler. */
        fun prepare(document: Document) {
            document.select("ruby,rt,rp").forEach { element ->
                element.tagName(when (element.normalName()) {
                    "ruby" -> RUBY
                    "rt" -> READING
                    else -> PAREN
                })
            }
        }
    }
}
