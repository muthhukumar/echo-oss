package com.muthukumar.echo.ime.view

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import com.muthukumar.echo.ime.Icons
import com.muthukumar.echo.ime.KeyboardTheme

/**
 * A grid of key-like buttons drawn on a Canvas (used by the text-editing panel). Each cell has an
 * icon or a label and an id. Cells can repeat while held (arrow keys, backspace).
 */
@SuppressLint("ViewConstructor")
class ButtonGridView(context: Context, private val onPress: (String) -> Unit) : View(context) {

    data class Cell(val id: String, val col: Float, val row: Float, val w: Float = 1f, val h: Float = 1f,
                    val icon: String? = null, val label: String? = null, val repeats: Boolean = false, val accent: Boolean = false)

    var theme: KeyboardTheme? = null
        set(value) { field = value; invalidate() }
    var cells: List<Cell> = emptyList()
        set(value) { field = value; invalidate() }
    var columns = 4f
    var rows = 4f
    /** Cells drawn as toggled on (e.g. selection mode). */
    var active: Set<String> = emptySet()
        set(value) { field = value; invalidate() }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val icon = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private var pressed: Cell? = null
    private val r = RectF()

    private fun rect(c: Cell): RectF {
        val t = theme!!
        val cw = width / columns
        val ch = height / rows
        r.set(c.col * cw + t.dp(3f), c.row * ch + t.dp(4f), (c.col + c.w) * cw - t.dp(3f), (c.row + c.h) * ch - t.dp(4f))
        return r
    }

    override fun onDraw(canvas: Canvas) {
        val t = theme ?: return
        // Own bounds only: parents let children draw outside them (key previews), so drawColor would paint over the strip.
        paint.color = t.kbBg
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        for (c in cells) {
            val rr = rect(c)
            paint.color = when {
                c.accent -> t.accent
                c === pressed -> t.keyMod
                c.id in active -> t.accentDim
                else -> t.key
            }
            canvas.drawRoundRect(rr, t.dp(8f), t.dp(8f), paint)
            val ink = if (c.accent) t.onAccent else if (c.id in active) t.accentInk else t.keyInk
            val cx = rr.centerX()
            val iconSize = t.dp(21f)
            val hasLabel = c.label != null
            val iy = if (hasLabel && c.icon != null) rr.centerY() - t.dp(8f) else rr.centerY()
            c.icon?.let {
                icon.color = ink; icon.strokeWidth = iconSize / 24f * 1.7f
                canvas.drawPath(Icons.path(it, cx, iy, iconSize), icon)
            }
            c.label?.let {
                text.typeface = t.sans; text.color = if (c.icon != null && !c.accent) t.keyInk2 else ink
                text.textSize = if (c.icon != null) t.dp(11f) else t.dp(14f)
                val ly = if (c.icon != null) rr.centerY() + t.dp(16f) else rr.centerY()
                canvas.drawText(it, cx, ly - (text.ascent() + text.descent()) / 2, text)
            }
        }
    }

    private var interval = 0L
    private val repeat = object : Runnable {
        override fun run() {
            val c = pressed ?: return
            onPress(c.id)
            interval = maxOf(30L, (interval * 0.85).toLong())
            postDelayed(this, interval)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressed = cells.firstOrNull { rect(it).contains(e.x, e.y) }
                pressed?.let { c ->
                    if (c.repeats) { onPress(c.id); interval = 90L; postDelayed(repeat, 400L) }
                }
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(repeat)
                pressed?.let { c -> if (!c.repeats && rect(c).contains(e.x, e.y)) onPress(c.id) }
                pressed = null; invalidate()
            }
            MotionEvent.ACTION_CANCEL -> { removeCallbacks(repeat); pressed = null; invalidate() }
        }
        return true
    }
}
