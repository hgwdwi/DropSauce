package org.koitharu.kotatsu.reader.ui.epub

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.Gravity
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.Window
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.koitharu.kotatsu.R
import kotlin.math.abs

/** A chapter-scoped gallery using already decoded images. No network or book mutation. */
internal class EpubIllustrationDialog(
    context: Context,
    private val images: List<Drawable>,
    initialIndex: Int,
) : Dialog(context, android.R.style.Theme_Material_NoActionBar) {
    private var index = initialIndex.coerceIn(images.indices)
    private lateinit var picture: IllustrationImageView
    private lateinit var counter: TextView
    private lateinit var previous: Button
    private lateinit var next: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
        }
        val top = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        val close = Button(context).apply {
            setText(R.string.tsubaki_illustration_close)
            setOnClickListener { dismiss() }
        }
        counter = TextView(context).apply {
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            textSize = 16f
        }
        top.addView(close)
        top.addView(counter, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(top, LinearLayout.LayoutParams(-1, -2))
        picture = IllustrationImageView(context) { delta -> move(delta) }
        root.addView(picture, LinearLayout.LayoutParams(-1, 0, 1f))
        val controls = LinearLayout(context).apply { gravity = Gravity.CENTER }
        previous = Button(context).apply {
            setText(R.string.tsubaki_illustration_previous)
            setOnClickListener { move(-1) }
        }
        next = Button(context).apply {
            setText(R.string.tsubaki_illustration_next)
            setOnClickListener { move(1) }
        }
        controls.addView(previous, LinearLayout.LayoutParams(0, -2, 1f))
        controls.addView(next, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(controls, LinearLayout.LayoutParams(-1, -2))
        setContentView(root)
        render()
    }

    override fun onStart() {
        super.onStart()
        window?.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
    }

    private fun move(delta: Int) {
        val target = index + delta
        if (target !in images.indices) return
        index = target
        render()
    }

    private fun render() {
        val label = context.getString(R.string.tsubaki_illustration_position, index + 1, images.size)
        counter.text = label
        picture.contentDescription = label
        picture.showImage(images[index])
        previous.isEnabled = index > 0
        next.isEnabled = index < images.lastIndex
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private class IllustrationImageView(context: Context, private val onPage: (Int) -> Unit) : ImageView(context) {
        private var zoom = 1f
        private var dx = 0f
        private var dy = 0f
        private var multiTouch = false
        private var downX = 0f
        private var downY = 0f
        private val transform = Matrix()
        private val density = resources.displayMetrics.density
        private val scaler = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                zoomAt(zoom * detector.scaleFactor, detector.focusX, detector.focusY)
                return true
            }
        })
        private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true
            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (!multiTouch) zoomAt(if (zoom > 1.01f) 1f else 2.5f, e.x, e.y)
                return true
            }
            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
                if (zoom > 1.01f && !scaler.isInProgress && e2.pointerCount == 1 && !multiTouch) {
                    dx -= distanceX
                    dy -= distanceY
                    updateMatrix()
                }
                return true
            }
        })

        init {
            scaleType = ScaleType.MATRIX
            setBackgroundColor(Color.BLACK)
        }

        fun showImage(image: Drawable) {
            zoom = 1f
            dx = 0f
            dy = 0f
            setImageDrawable(image)
            updateMatrix()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            updateMatrix()
        }

        private fun zoomAt(target: Float, x: Float, y: Float) {
            val newZoom = target.coerceIn(1f, 4f)
            val ratio = newZoom / zoom
            dx = (x - width / 2f) - ((x - width / 2f) - dx) * ratio
            dy = (y - height / 2f) - ((y - height / 2f) - dy) * ratio
            zoom = newZoom
            updateMatrix()
        }

        private fun updateMatrix() {
            val image = drawable ?: return
            if (width <= 0 || height <= 0 || image.intrinsicWidth <= 0 || image.intrinsicHeight <= 0) return
            val fit = minOf(width.toFloat() / image.intrinsicWidth, height.toFloat() / image.intrinsicHeight)
            val scale = fit * zoom
            val iw = image.intrinsicWidth * scale
            val ih = image.intrinsicHeight * scale
            val maxX = ((iw - width) / 2f).coerceAtLeast(0f)
            val maxY = ((ih - height) / 2f).coerceAtLeast(0f)
            dx = dx.coerceIn(-maxX, maxX)
            dy = dy.coerceIn(-maxY, maxY)
            transform.setScale(scale, scale)
            transform.postTranslate((width - iw) / 2f + dx, (height - ih) / 2f + dy)
            imageMatrix = transform
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    multiTouch = false
                    downX = event.x
                    downY = event.y
                }
                MotionEvent.ACTION_POINTER_DOWN -> multiTouch = true
            }
            scaler.onTouchEvent(event)
            gestures.onTouchEvent(event)
            if (event.actionMasked == MotionEvent.ACTION_UP && !multiTouch && zoom <= 1.01f) {
                val x = event.x - downX
                val y = event.y - downY
                if (abs(x) >= 64 * density && abs(x) > abs(y) * 1.5f) onPage(if (x < 0) 1 else -1)
            }
            return true
        }
    }
}
