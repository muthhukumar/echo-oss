package com.muthukumar.echo.ime.view

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.muthukumar.echo.ime.Icons
import com.muthukumar.echo.ime.KeyboardTheme

/**
 * The row above the keys. While typing it shows three suggestions (the middle one is what space
 * commits, in bold) between a toolbar button and voice input. With nothing typed it shows the
 * toolbar: clipboard, emoji, the capture pill, one-handed mode, settings and voice.
 */
@SuppressLint("ViewConstructor")
class StripView(context: Context, private val listener: Listener) : View(context) {

    interface Listener {
        fun onSuggestion(word: String)
        fun onSuggestionLongPress(word: String)
        fun onToolbar(item: Item)
    }

    enum class Item { TOOLBAR, CLIPBOARD, EMOJI, CAPTURE, ONE_HANDED, SETTINGS, VOICE, EDIT }

    var theme: KeyboardTheme? = null
        set(value) { field = value; invalidate() }
    var suggestions: List<String> = emptyList()
        set(value) { field = value; invalidate() }
    /** Show the toolbar instead of the suggestions. */
    var toolbar = true
        set(value) { if (field != value) { field = value; invalidate() } }
    /** Capture is switched on (not paused). */
    var captureOn = true
        set(value) { if (field != value) { field = value; invalidate() } }
    /** This field is actually being captured (not a password field, not a denylisted app). */
    var captureHere = false
        set(value) { if (field != value) { field = value; invalidate() } }
    private val recording get() = captureOn && captureHere
    /** Words that can be forgotten with a long press (personal words). */
    var forgettable: Set<String> = emptySet()

    private val heightPx get() = (theme?.dp(46f) ?: 92f).toInt()
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), heightPx)

    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val icon = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val pressed = RectF()
    private var hasPressed = false

    private data class Hit(val rect: RectF, val item: Item? = null, val word: String? = null)
    private val hits = ArrayList<Hit>()

    override fun onDraw(canvas: Canvas) {
        val t = theme ?: return
        paint.color = t.kbBg
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        hits.clear()
        if (hasPressed) { paint.color = t.keyMod; canvas.drawRoundRect(pressed, t.dp(10f), t.dp(10f), paint) }
        if (toolbar || suggestions.all { it.isEmpty() }) drawToolbar(canvas, t) else drawSuggestions(canvas, t)
    }

    private fun drawToolbar(canvas: Canvas, t: KeyboardTheme) {
        val items = listOf(Item.CLIPBOARD, Item.EMOJI, Item.CAPTURE, Item.EDIT, Item.ONE_HANDED, Item.SETTINGS, Item.VOICE)
        val pillW = t.dp(104f)
        val cell = (width - pillW) / (items.size - 1)
        var x = 0f
        val cy = height / 2f
        for (it in items) {
            if (it == Item.CAPTURE) {
                val r = RectF(x + t.dp(4f), cy - t.dp(15f), x + pillW - t.dp(4f), cy + t.dp(15f))
                paint.color = t.key
                canvas.drawRoundRect(r, r.height() / 2, r.height() / 2, paint)
                val dotX = r.left + t.dp(14f)
                paint.color = if (recording) t.rec else t.keyInk3
                canvas.drawCircle(dotX, cy, t.dp(3.5f), paint)
                text.typeface = t.sans; text.textSize = t.dp(12.5f); text.color = t.keyInk; text.isFakeBoldText = true
                text.textAlign = Paint.Align.LEFT
                canvas.drawText(if (!captureOn) "Paused" else if (captureHere) "Capturing" else "Not here", dotX + t.dp(9f), cy - (text.ascent() + text.descent()) / 2, text)
                text.textAlign = Paint.Align.CENTER; text.isFakeBoldText = false
                hits += Hit(RectF(x, 0f, x + pillW, height.toFloat()), item = it)
                x += pillW
            } else {
                val name = when (it) {
                    Item.CLIPBOARD -> "clip"; Item.EMOJI -> "emoji"; Item.EDIT -> "edit"; Item.ONE_HANDED -> "onehand"
                    Item.SETTINGS -> "gear"; Item.VOICE -> "mic"; else -> "grid"
                }
                drawIcon(canvas, name, x + cell / 2, cy, t.dp(21f), t.keyInk2)
                hits += Hit(RectF(x, 0f, x + cell, height.toFloat()), item = it)
                x += cell
            }
        }
    }

    private fun drawSuggestions(canvas: Canvas, t: KeyboardTheme) {
        val side = t.dp(44f)
        val cy = height / 2f
        drawIcon(canvas, "grid", side / 2, cy, t.dp(19f), t.keyInk2)
        if (recording) { paint.color = t.rec; canvas.drawCircle(side / 2 + t.dp(9f), cy - t.dp(9f), t.dp(3f), paint) }
        hits += Hit(RectF(0f, 0f, side, height.toFloat()), item = Item.TOOLBAR)
        drawIcon(canvas, "mic", width - side / 2, cy, t.dp(20f), t.keyInk2)
        hits += Hit(RectF(width - side, 0f, width.toFloat(), height.toFloat()), item = Item.VOICE)
        val cell = (width - 2 * side) / 3f
        for (i in 0 until 3) {
            val w = suggestions.getOrNull(i).orEmpty()
            val left = side + i * cell
            if (i == 1) {
                paint.color = t.line
                canvas.drawRect(left, cy - t.dp(10f), left + t.dp(1f), cy + t.dp(10f), paint)
                canvas.drawRect(left + cell - t.dp(1f), cy - t.dp(10f), left + cell, cy + t.dp(10f), paint)
            }
            if (w.isEmpty()) continue
            text.typeface = t.sans
            text.textSize = t.dp(16f)
            text.isFakeBoldText = i == 1
            text.color = if (i == 1) t.keyInk else t.keyInk2
            val shown = TextUtils.ellipsize(w, text, cell - t.dp(12f), TextUtils.TruncateAt.END).toString()
            canvas.drawText(shown, left + cell / 2, cy - (text.ascent() + text.descent()) / 2, text)
            text.isFakeBoldText = false
            hits += Hit(RectF(left, 0f, left + cell, height.toFloat()), word = w)
        }
    }

    private fun drawIcon(canvas: Canvas, name: String, cx: Float, cy: Float, size: Float, color: Int) {
        icon.color = color
        icon.strokeWidth = size / 24f * 1.7f
        canvas.drawPath(Icons.path(name, cx, cy, size), icon)
    }

    private var downHit: Hit? = null
    private val longPress = Runnable {
        val w = downHit?.word ?: return@Runnable
        if (w.lowercase() in forgettable) { listener.onSuggestionLongPress(w); downHit = null; hasPressed = false; invalidate() }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downHit = hits.firstOrNull { it.rect.contains(e.x, e.y) }
                downHit?.let { pressed.set(it.rect); pressed.inset(2f, 6f); hasPressed = true; invalidate() }
                postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                val h = downHit
                if (h != null && h.rect.contains(e.x, e.y)) {
                    if (h.word != null) listener.onSuggestion(h.word) else h.item?.let { listener.onToolbar(it) }
                }
                downHit = null; hasPressed = false; invalidate()
            }
            MotionEvent.ACTION_CANCEL -> { removeCallbacks(longPress); downHit = null; hasPressed = false; invalidate() }
        }
        return true
    }
}
