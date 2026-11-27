package com.privacyscreen.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random

/**
 * Full-screen panic cover. Draws the chosen decoy (Black / Fake Updating / Fake Home / Cracked).
 * Double-tap requests restore: directly if no PIN is set, otherwise a drawn PIN pad appears.
 */
class PanicView(ctx: Context) : View(ctx) {

    var onRestore: (() -> Unit)? = null
    var onWrongPin: (() -> Unit)? = null

    private var pinMode = false
    private val entered = StringBuilder()
    private var lastTapMs = 0L

    private val crackLines: List<FloatArray> by lazy { buildCracks() }

    fun startPinEntry() {
        if (Prefs.pinIsSet(context)) { pinMode = true; entered.clear(); invalidate() }
        else onRestore?.invoke()
    }

    fun isPinMode() = pinMode

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action != MotionEvent.ACTION_UP) return true
        if (pinMode) { handlePinTap(e.x, e.y); return true }
        val now = System.currentTimeMillis()
        if (now - lastTapMs < 350) {
            lastTapMs = 0L
            if (Prefs.pinIsSet(context)) { pinMode = true; entered.clear(); invalidate() }
            else onRestore?.invoke()
        } else lastTapMs = now
        return true
    }

    // PIN pad geometry: 3 cols x 4 rows in the lower 2/3 of the screen
    private fun pinCell(x: Float, y: Float): String? {
        val w = width.toFloat(); val h = height.toFloat()
        val gridTop = h * 0.34f; val cellW = w / 3f; val cellH = (h - gridTop) / 4f
        if (y < gridTop) return null
        val col = (x / cellW).toInt().coerceIn(0, 2)
        val row = ((y - gridTop) / cellH).toInt().coerceIn(0, 3)
        val keys = arrayOf(
            arrayOf("1", "2", "3"),
            arrayOf("4", "5", "6"),
            arrayOf("7", "8", "9"),
            arrayOf("C", "0", "⌫")
        )
        return keys[row][col]
    }

    private fun handlePinTap(x: Float, y: Float) {
        val key = pinCell(x, y) ?: return
        when (key) {
            "C" -> entered.clear()
            "⌫" -> if (entered.isNotEmpty()) entered.deleteCharAt(entered.length - 1)
            else -> {
                if (entered.length < 4) entered.append(key)
                if (entered.length == 4) {
                    if (Prefs.verifyPin(context, entered.toString())) {
                        pinMode = false; entered.clear(); onRestore?.invoke()
                    } else {
                        entered.clear(); onWrongPin?.invoke()
                    }
                }
            }
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat(); val h = height.toFloat()
        if (w == 0f || h == 0f) return
        if (pinMode) { drawPinPad(canvas, w, h); return }
        when (Prefs.panicMode(context)) {
            "Fake Updating" -> drawUpdating(canvas, w, h)
            "Fake Home" -> drawFakeHome(canvas, w, h)
            "Cracked" -> drawCracked(canvas, w, h)
            else -> canvas.drawColor(Color.BLACK)
        }
    }

    private fun textPaint(size: Float, color: Int, align: Paint.Align = Paint.Align.CENTER) =
        Paint().apply { this.textSize = size; this.color = color; this.textAlign = align; isAntiAlias = true }

    private fun drawUpdating(canvas: Canvas, w: Float, h: Float) {
        canvas.drawColor(Color.rgb(10, 14, 24))
        val cx = w / 2f; val cy = h * 0.38f; val r = 54f * resources.displayMetrics.density / 2.4f
        val arc = Paint().apply { color = Color.rgb(90, 160, 255); style = Paint.Style.STROKE; strokeWidth = 9f; isAntiAlias = true; strokeCap = Paint.Cap.ROUND }
        canvas.drawArc(RectF(cx - r, cy - r, cx + r, cy + r), -90f, 260f, false, arc)
        canvas.drawText("Updating system…", cx, h * 0.52f, textPaint(56f, Color.WHITE))
        canvas.drawText("47%", cx, h * 0.58f, textPaint(44f, Color.rgb(170, 190, 220)))
        val barBg = Paint().apply { color = Color.rgb(40, 50, 70) }
        val barFg = Paint().apply { color = Color.rgb(90, 160, 255) }
        val bw = w * 0.6f; val bx = (w - bw) / 2f; val by = h * 0.63f
        canvas.drawRoundRect(RectF(bx, by, bx + bw, by + 14f), 7f, 7f, barBg)
        canvas.drawRoundRect(RectF(bx, by, bx + bw * 0.47f, by + 14f), 7f, 7f, barFg)
        canvas.drawText("Do not turn off your device", cx, h * 0.70f, textPaint(34f, Color.rgb(130, 145, 170)))
    }

    private fun drawFakeHome(canvas: Canvas, w: Float, h: Float) {
        canvas.drawColor(Color.rgb(16, 20, 38))
        val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        canvas.drawText(time, w / 2f, h * 0.14f, textPaint(120f, Color.WHITE))
        canvas.drawText(SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(Date()), w / 2f, h * 0.185f, textPaint(38f, Color.rgb(190, 200, 225)))
        val colors = intArrayOf(
            Color.rgb(66, 133, 244), Color.rgb(234, 67, 53), Color.rgb(251, 188, 5), Color.rgb(52, 168, 83),
            Color.rgb(171, 71, 188), Color.rgb(38, 198, 218), Color.rgb(255, 112, 67), Color.rgb(158, 157, 36),
            Color.rgb(92, 107, 192), Color.rgb(239, 83, 80), Color.rgb(102, 187, 106), Color.rgb(255, 202, 40),
            Color.rgb(126, 87, 194), Color.rgb(41, 182, 246), Color.rgb(212, 225, 87), Color.rgb(255, 138, 101),
            Color.rgb(120, 144, 156), Color.rgb(240, 98, 146), Color.rgb(77, 208, 225), Color.rgb(174, 213, 129)
        )
        val labels = arrayOf("C", "M", "P", "G", "S", "W", "N", "F", "D", "Y", "T", "B", "K", "R", "A", "E", "H", "I", "O", "U")
        val cols = 4; val rows = 5
        val margin = w * 0.08f; val gap = w * 0.06f
        val cell = (w - margin * 2 - gap * (cols - 1)) / cols
        val top = h * 0.26f
        val bg = Paint().apply { isAntiAlias = true }
        for (i in 0 until cols * rows) {
            val col = i % cols; val row = i / cols
            val x = margin + col * (cell + gap); val y = top + row * (cell + gap * 1.5f)
            bg.color = colors[i]
            canvas.drawRoundRect(RectF(x, y, x + cell, y + cell), cell * 0.24f, cell * 0.24f, bg)
            canvas.drawText(labels[i], x + cell / 2f, y + cell * 0.66f, textPaint(cell * 0.44f, Color.WHITE))
        }
    }

    private fun buildCracks(): List<FloatArray> {
        val rnd = Random(42)
        val lines = mutableListOf<FloatArray>()
        // Main cracks radiating from the top-right corner area (fractions of w/h)
        val origins = listOf(0.82f to 0.06f, 0.95f to 0.22f, 0.7f to 0.0f)
        for ((ox, oy) in origins) {
            var x = ox; var y = oy
            val steps = 7
            for (s in 0 until steps) {
                val nx = x - (0.03f + rnd.nextFloat() * 0.09f)
                val ny = y + (0.02f + rnd.nextFloat() * 0.08f)
                lines.add(floatArrayOf(x, y, nx, ny))
                // occasional branch
                if (rnd.nextFloat() < 0.5f) {
                    lines.add(floatArrayOf(nx, ny, nx - rnd.nextFloat() * 0.1f, ny + 0.04f + rnd.nextFloat() * 0.07f))
                }
                x = nx; y = ny
            }
        }
        return lines
    }

    private fun drawCracked(canvas: Canvas, w: Float, h: Float) {
        canvas.drawColor(Color.BLACK)
        val p = Paint().apply { color = Color.argb(220, 235, 240, 245); strokeWidth = 2.4f; isAntiAlias = true }
        for (l in crackLines) canvas.drawLine(l[0] * w, l[1] * h, l[2] * w, l[3] * h, p)
        val p2 = Paint().apply { color = Color.argb(120, 200, 210, 220); strokeWidth = 1.2f; isAntiAlias = true }
        for (l in crackLines) canvas.drawLine(l[0] * w + 3f, l[1] * h, l[2] * w + 3f, l[3] * h, p2)
    }

    private fun drawPinPad(canvas: Canvas, w: Float, h: Float) {
        canvas.drawColor(Color.BLACK)
        canvas.drawText("Enter PIN to restore", w / 2f, h * 0.16f, textPaint(46f, Color.WHITE))
        // Dots
        val dotPaint = Paint().apply { isAntiAlias = true }
        val r = 13f; val gap = 52f; val startX = w / 2f - gap * 1.5f; val cy = h * 0.23f
        for (i in 0 until 4) {
            dotPaint.color = Color.WHITE
            dotPaint.style = if (i < entered.length) Paint.Style.FILL else Paint.Style.STROKE
            dotPaint.strokeWidth = 2.5f
            canvas.drawCircle(startX + i * gap, cy, r, dotPaint)
        }
        val keys = arrayOf(
            arrayOf("1", "2", "3"), arrayOf("4", "5", "6"),
            arrayOf("7", "8", "9"), arrayOf("C", "0", "⌫")
        )
        val gridTop = h * 0.34f; val cellW = w / 3f; val cellH = (h - gridTop) / 4f
        val circlePaint = Paint().apply { color = Color.argb(36, 255, 255, 255); isAntiAlias = true }
        val radius = minOf(cellW, cellH) * 0.32f
        for (row in 0 until 4) for (col in 0 until 3) {
            val cx = col * cellW + cellW / 2f; val cyy = gridTop + row * cellH + cellH / 2f
            canvas.drawCircle(cx, cyy, radius, circlePaint)
            canvas.drawText(keys[row][col], cx, cyy + 16f, textPaint(52f, Color.WHITE))
        }
    }
}
