package com.privacyscreen.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View

/** Full-screen tint drawn everywhere except the peek strip; optional dot/line pattern and edge darkening. */
class FilterView(ctx: Context) : View(ctx) {

    var stripCenterY: Float = -1f // px; -1 = use pref fraction on first draw
    private val tintPaint = Paint()
    private val patternPaint = Paint().apply { color = Color.argb(80, 0, 0, 0) }
    private val linePaint = Paint().apply { color = Color.WHITE; alpha = 60; strokeWidth = 2f }
    private var edgePaint: Paint? = null
    private var edgeW = 0; private var edgeH = 0

    fun stripHeightPx(): Float = 180f * resources.displayMetrics.density

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width; val h = height
        if (w == 0 || h == 0) return
        val peek = Prefs.peekMode(context)
        if (stripCenterY < 0) stripCenterY = Prefs.stripYFraction(context) * h
        val half = stripHeightPx() / 2f
        val stripTop = (stripCenterY - half).coerceAtLeast(0f)
        val stripBottom = (stripCenterY + half).coerceAtMost(h.toFloat())

        tintPaint.color = Prefs.filterColor(context)
        if (peek) {
            canvas.drawRect(0f, 0f, w.toFloat(), stripTop, tintPaint)
            canvas.drawRect(0f, stripBottom, w.toFloat(), h.toFloat(), tintPaint)
        } else {
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), tintPaint)
        }

        // Pattern overlay (clipped out of the peek strip)
        val pattern = Prefs.pattern(context)
        if (pattern != "None") {
            canvas.save()
            if (peek) canvas.clipOutRect(0f, stripTop, w.toFloat(), stripBottom)
            val density = resources.displayMetrics.density
            if (pattern == "Dots") {
                val spacing = 16f * density; val r = 2.1f * density
                var row = 0
                var y = spacing / 2
                while (y < h) {
                    var x = if (row % 2 == 0) spacing / 2 else spacing
                    while (x < w) { canvas.drawCircle(x, y, r, patternPaint); x += spacing }
                    y += spacing; row++
                }
            } else { // Lines
                val spacing = 6f * density
                patternPaint.strokeWidth = 1.4f * density
                var y = spacing / 2
                while (y < h) { canvas.drawLine(0f, y, w.toFloat(), y, patternPaint); y += spacing }
            }
            canvas.restore()
        }

        // Edge darkening gradient
        if (Prefs.edgeDarkening(context)) {
            if (edgePaint == null || edgeW != w || edgeH != h) {
                edgeW = w; edgeH = h
                val radius = maxOf(w, h) * 0.72f
                val grad = RadialGradient(
                    w / 2f, h / 2f, radius,
                    intArrayOf(Color.argb(0, 0, 0, 0), Color.argb(60, 0, 0, 0), Color.argb(150, 0, 0, 0)),
                    floatArrayOf(0f, 0.62f, 1f), Shader.TileMode.CLAMP
                )
                edgePaint = Paint().apply { shader = grad }
            }
            canvas.save()
            if (peek) canvas.clipOutRect(0f, stripTop, w.toFloat(), stripBottom)
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), edgePaint!!)
            canvas.restore()
        }

        // Peek strip border lines
        if (peek) {
            canvas.drawLine(0f, stripTop, w.toFloat(), stripTop, linePaint)
            canvas.drawLine(0f, stripBottom, w.toFloat(), stripBottom, linePaint)
        }
    }
}
