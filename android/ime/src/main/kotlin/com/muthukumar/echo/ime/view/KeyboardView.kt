package com.muthukumar.echo.ime.view

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import com.muthukumar.echo.engine.GestureDecoder
import com.muthukumar.echo.engine.Key
import com.muthukumar.echo.engine.KeyType
import com.muthukumar.echo.engine.KeyboardLayout
import com.muthukumar.echo.ime.Icons
import com.muthukumar.echo.ime.KeyboardTheme
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * The key area, drawn on a Canvas for latency (no view per key). Handles taps, long-press
 * alternates, swipe typing with a trail, space-bar cursor drag, and backspace repeat and
 * swipe-to-select. Everything it decides is reported through [Listener]; the text logic lives in
 * InputController.
 */
@SuppressLint("ViewConstructor")
class KeyboardView(context: Context, private val listener: Listener) : View(context) {

    interface Listener {
        fun onKeyDown(key: Key)
        fun onKey(key: Key)
        fun onText(text: String)
        fun onBackspace()
        fun onBackspaceSelect(words: Int)
        fun onBackspaceSelectDone(words: Int)
        fun onCursorDrag(steps: Int)
        fun onLongPressSpace()
        fun onGestureStart()
        fun onGesture(points: List<GestureDecoder.Point>)
        fun onAlternateSpecial(text: String)
    }

    var theme: KeyboardTheme? = null
        set(value) { field = value; invalidate() }
    var layout: KeyboardLayout? = null
        set(value) { field = value; cancelAll(); requestLayout(); invalidate() }
    var rowHeightPx: Float = 54f
        set(value) { field = value; requestLayout() }
    var shifted = false
        set(value) { if (field != value) { field = value; invalidate() } }
    var capsLock = false
        set(value) { if (field != value) { field = value; invalidate() } }
    var actionIcon = "enter"
        set(value) { if (field != value) { field = value; invalidate() } }
    var gestureEnabled = true
    var showTrail = true
    var showPreview = true
    var spaceCursor = true
    var spaceLabel = "English"

    // ---- geometry ----
    private val keyW get() = width / (layout?.width ?: 10f)
    private val gapX get() = (theme?.dp(3f) ?: 6f)
    private val gapY get() = (theme?.dp(4.5f) ?: 9f)
    private val radius get() = (theme?.dp(8f) ?: 16f)

    private fun rectOf(k: Key, out: RectF = RectF()): RectF {
        out.set(k.x * keyW + gapX, k.y * rowHeightPx + gapY, (k.x + k.w) * keyW - gapX, (k.y + k.h) * rowHeightPx - gapY)
        return out
    }

    fun keyCenterPx(k: Key) = GestureDecoder.Point(k.cx * keyW, k.cy * rowHeightPx)
    val keyWidthPx: Float get() = keyW

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val rows = layout?.rowCount ?: 4
        setMeasuredDimension(w, (rows * rowHeightPx).toInt() + (theme?.dp(4f) ?: 0f).toInt())
    }

    // ---- paints ----
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val tmp = RectF()

    // ---- touch state ----
    private enum class Mode { NONE, KEY, GESTURE, SPACE_DRAG, BACKSPACE, BACKSPACE_SELECT, ALTERNATES }
    private var mode = Mode.NONE
    private var activePointer = -1
    private var downKey: Key? = null
    private var pressedKey: Key? = null
    private var downX = 0f
    private var downY = 0f
    private var lastDragSteps = 0
    private var selectWords = 0
    private val gesturePoints = ArrayList<GestureDecoder.Point>(256)
    private var trailFadeStart = 0L
    private var altKeys: List<String> = emptyList()
    private var altIndex = -1
    private var altRect = RectF()
    private var longPressFired = false

    private val longPress = Runnable { onLongPress() }
    private var repeatInterval = 0L
    private val repeat = object : Runnable {
        override fun run() {
            if (mode != Mode.BACKSPACE) return
            listener.onBackspace()
            repeatInterval = max(REPEAT_MIN_MS, (repeatInterval * 0.85).toLong())
            postDelayed(this, repeatInterval)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val l = layout ?: return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> down(e.getPointerId(0), e.x, e.y, l)
            MotionEvent.ACTION_POINTER_DOWN -> {
                // Fast typing: a second finger lands before the first lifts. Finish the first key now.
                if (mode == Mode.KEY) finishKey()
                else if (mode != Mode.NONE) return true
                val i = e.actionIndex
                down(e.getPointerId(i), e.getX(i), e.getY(i), l)
            }
            MotionEvent.ACTION_MOVE -> {
                val i = e.findPointerIndex(activePointer)
                if (i >= 0) move(e, i)
            }
            MotionEvent.ACTION_POINTER_UP -> if (e.getPointerId(e.actionIndex) == activePointer) up()
            MotionEvent.ACTION_UP -> if (e.getPointerId(e.actionIndex) == activePointer) up()
            MotionEvent.ACTION_CANCEL -> cancelAll()
        }
        return true
    }

    private fun down(pointer: Int, x: Float, y: Float, l: KeyboardLayout) {
        val k = l.keyAt(x / keyW, y / rowHeightPx) ?: return
        activePointer = pointer
        downKey = k
        pressedKey = k
        downX = x; downY = y
        longPressFired = false
        gesturePoints.clear()
        gesturePoints += GestureDecoder.Point(x, y)
        listener.onKeyDown(k)
        when (k.type) {
            KeyType.BACKSPACE -> {
                mode = Mode.BACKSPACE
                listener.onBackspace()
                repeatInterval = REPEAT_START_MS
                postDelayed(repeat, REPEAT_DELAY_MS)
            }
            KeyType.SPACE -> { mode = Mode.KEY; lastDragSteps = 0; postDelayed(longPress, LONG_PRESS_MS) }
            else -> { mode = Mode.KEY; postDelayed(longPress, LONG_PRESS_MS) }
        }
        invalidate()
    }

    private fun move(e: MotionEvent, i: Int) {
        val x = e.getX(i)
        val y = e.getY(i)
        val k = downKey ?: return
        val dx = x - downX
        val dist = hypot(dx, y - downY)
        when (mode) {
            Mode.KEY -> {
                if (k.type == KeyType.SPACE && spaceCursor && abs(dx) > keyW * 0.5f) {
                    removeCallbacks(longPress)
                    mode = Mode.SPACE_DRAG
                } else if (k.isLetter && gestureEnabled && !longPressFired && dist > keyW * GESTURE_START) {
                    removeCallbacks(longPress)
                    mode = Mode.GESTURE
                    pressedKey = null
                    listener.onGestureStart()
                    for (h in 0 until e.historySize) gesturePoints += GestureDecoder.Point(e.getHistoricalX(i, h), e.getHistoricalY(i, h))
                    gesturePoints += GestureDecoder.Point(x, y)
                    invalidate()
                } else if (dist > keyW * 0.7f && !longPressFired) {
                    // Slid off a key: follow the finger to the key under it (no gesture).
                    layout?.keyAt(x / keyW, y / rowHeightPx)?.let { nk ->
                        if (nk !== pressedKey && nk.type == KeyType.CHAR && k.type == KeyType.CHAR) {
                            removeCallbacks(longPress); pressedKey = nk; downKey = nk; downX = x; downY = y
                            postDelayed(longPress, LONG_PRESS_MS); invalidate()
                        }
                    }
                } else if (k.isLetter) {
                    gesturePoints += GestureDecoder.Point(x, y)
                }
            }
            Mode.GESTURE -> {
                for (h in 0 until e.historySize) gesturePoints += GestureDecoder.Point(e.getHistoricalX(i, h), e.getHistoricalY(i, h))
                gesturePoints += GestureDecoder.Point(x, y)
                invalidate()
            }
            Mode.SPACE_DRAG -> {
                val steps = (dx / (keyW * 0.45f)).toInt()
                if (steps != lastDragSteps) { listener.onCursorDrag(steps - lastDragSteps); lastDragSteps = steps }
            }
            Mode.BACKSPACE -> if (dx < -keyW * 0.6f) {
                removeCallbacks(repeat)
                mode = Mode.BACKSPACE_SELECT
                selectWords = 0
            }
            Mode.BACKSPACE_SELECT -> {
                val words = max(0, (-dx / (keyW * 0.8f)).toInt())
                if (words != selectWords) { selectWords = words; listener.onBackspaceSelect(words) }
            }
            Mode.ALTERNATES -> {
                if (altKeys.isEmpty()) return
                val cell = altRect.width() / altKeys.size
                val idx = ((x - altRect.left) / cell).toInt().coerceIn(0, altKeys.size - 1)
                if (idx != altIndex) { altIndex = idx; invalidate() }
            }
            Mode.NONE -> {}
        }
    }

    private fun up() {
        removeCallbacks(longPress)
        removeCallbacks(repeat)
        when (mode) {
            Mode.KEY -> finishKey()
            Mode.GESTURE -> {
                val pts = ArrayList(gesturePoints)
                trailFadeStart = SystemClock.uptimeMillis()
                listener.onGesture(pts)
                postInvalidateOnAnimation()
            }
            Mode.BACKSPACE_SELECT -> listener.onBackspaceSelectDone(selectWords)
            Mode.ALTERNATES -> altKeys.getOrNull(altIndex)?.let { alt ->
                if (alt == "emoji") listener.onAlternateSpecial(alt) else listener.onText(alt)
            }
            else -> {}
        }
        mode = Mode.NONE
        activePointer = -1
        pressedKey = null
        downKey = null
        altKeys = emptyList()
        invalidate()
    }

    private fun finishKey() {
        removeCallbacks(longPress)
        val k = downKey
        if (k != null && !longPressFired) listener.onKey(k)
        pressedKey = null
        downKey = null
        mode = Mode.NONE
        invalidate()
    }

    private fun onLongPress() {
        val k = downKey ?: return
        if (mode != Mode.KEY) return
        longPressFired = true
        if (k.type == KeyType.SPACE) { listener.onLongPressSpace(); return }
        if (k.type == KeyType.SHIFT) { listener.onAlternateSpecial("capslock"); return }
        if (k.alternates.isEmpty()) return
        altKeys = k.alternates.map { if (shifted || capsLock) it.uppercase() else it }
        altIndex = 0
        val cell = keyW * 0.9f
        val r = rectOf(k)
        val w = cell * altKeys.size
        val left = (r.centerX() - cell / 2f).coerceIn(0f, max(0f, width - w))
        altRect.set(left, r.top - rowHeightPx * 1.05f, left + w, r.top - rowHeightPx * 0.05f)
        mode = Mode.ALTERNATES
        invalidate()
    }

    fun cancelAll() {
        removeCallbacks(longPress)
        removeCallbacks(repeat)
        mode = Mode.NONE
        pressedKey = null
        downKey = null
        altKeys = emptyList()
        gesturePoints.clear()
        invalidate()
    }

    // ---- drawing ----
    override fun onDraw(canvas: Canvas) {
        val t = theme ?: return
        val l = layout ?: return
        // Fill only our own bounds: the parent lets previews draw above us, so drawColor would paint over the strip.
        keyPaint.color = t.kbBg
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), keyPaint)
        for (k in l.keys) drawKey(canvas, k, t)
        if (showTrail && gesturePoints.size > 1 && (mode == Mode.GESTURE || trailFadeStart > 0)) drawTrail(canvas, t)
        val pk = pressedKey
        if (showPreview && pk != null && pk.type == KeyType.CHAR && mode == Mode.KEY && !longPressFired) drawPreview(canvas, pk, t)
        if (mode == Mode.ALTERNATES && altKeys.isNotEmpty()) drawAlternates(canvas, t)
    }

    private fun drawKey(canvas: Canvas, k: Key, t: KeyboardTheme) {
        val r = rectOf(k, tmp)
        val pressed = k === pressedKey
        val fill = when {
            k.type == KeyType.ACTION -> t.accent
            pressed -> if (k.type == KeyType.CHAR || k.type == KeyType.SPACE) t.keyMod else t.key
            k.type == KeyType.SHIFT && capsLock -> t.accentDim
            isModifier(k) -> t.keyMod
            else -> t.key
        }
        if (t.keyBorders && k.type != KeyType.ACTION) {
            keyPaint.color = t.keyEdge
            canvas.drawRoundRect(r.left, r.top + t.dp(1f), r.right, r.bottom + t.dp(1f), radius, radius, keyPaint)
        }
        keyPaint.color = fill
        if (!t.keyBorders && !pressed && k.type != KeyType.ACTION && !isModifier(k) && k.type != KeyType.SPACE) {
            // Borderless: keys sit flush on the background, only a faint shape.
            keyPaint.color = fill
        }
        canvas.drawRoundRect(r, radius, radius, keyPaint)
        val cx = r.centerX()
        val cy = r.centerY()
        val ink = if (k.type == KeyType.ACTION) t.onAccent else t.keyInk
        when (k.type) {
            KeyType.SHIFT -> drawIcon(canvas, "shift", cx, cy, t.dp(21f), if (shifted || capsLock) t.accentInk else ink, filled = shifted || capsLock)
            KeyType.BACKSPACE -> drawIcon(canvas, "bksp", cx, cy, t.dp(22f), ink)
            KeyType.ACTION -> drawIcon(canvas, actionIcon, cx, cy, t.dp(22f), ink)
            KeyType.SPACE -> {
                textPaint.typeface = t.sans; textPaint.textSize = t.dp(11f); textPaint.color = t.keyInk3
                textPaint.letterSpacing = 0.04f
                canvas.drawText(spaceLabel, cx, cy - (textPaint.ascent() + textPaint.descent()) / 2, textPaint)
                textPaint.letterSpacing = 0f
            }
            KeyType.SYMBOLS, KeyType.ALPHA, KeyType.SYMBOLS_MORE -> {
                textPaint.typeface = t.sans; textPaint.textSize = t.dp(13.5f); textPaint.color = ink; textPaint.isFakeBoldText = true
                canvas.drawText(k.label, cx, cy - (textPaint.ascent() + textPaint.descent()) / 2, textPaint)
                textPaint.isFakeBoldText = false
            }
            KeyType.EMOJI -> drawIcon(canvas, "emoji", cx, cy, t.dp(21f), ink)
            KeyType.CHAR -> {
                val label = labelOf(k)
                textPaint.typeface = t.sans
                textPaint.color = ink
                textPaint.textSize = when {
                    label.length > 2 -> t.dp(15f)
                    k.w > 2f -> t.dp(24f)
                    isModifier(k) -> t.dp(19f)
                    else -> t.dp(22.5f)
                }
                canvas.drawText(label, cx, cy - (textPaint.ascent() + textPaint.descent()) / 2, textPaint)
                k.hint?.let { h ->
                    textPaint.typeface = t.mono; textPaint.textSize = t.dp(9.5f); textPaint.color = t.keyInk3
                    canvas.drawText(h, r.right - t.dp(6f), r.top + t.dp(11f), textPaint)
                }
            }
        }
    }

    private fun isModifier(k: Key) = when (k.type) {
        KeyType.SHIFT, KeyType.BACKSPACE, KeyType.SYMBOLS, KeyType.SYMBOLS_MORE, KeyType.ALPHA, KeyType.EMOJI -> true
        KeyType.CHAR -> k.w <= 1f && (k.text == "," || k.text == ".") && (layout?.keys?.lastOrNull()?.y == k.y)
        else -> false
    }

    private fun labelOf(k: Key): String {
        val s = k.label
        return if ((shifted || capsLock) && k.isLetter) s.uppercase() else s
    }

    private fun drawIcon(canvas: Canvas, name: String, cx: Float, cy: Float, size: Float, color: Int, filled: Boolean = false) {
        if (!Icons.has(name)) return
        iconPaint.color = color
        iconPaint.strokeWidth = size / 24f * 1.8f
        iconPaint.style = if (filled) Paint.Style.FILL_AND_STROKE else Paint.Style.STROKE
        canvas.drawPath(Icons.path(name, cx, cy, size), iconPaint)
    }

    private fun drawPreview(canvas: Canvas, k: Key, t: KeyboardTheme) {
        val r = rectOf(k)
        val w = r.width() + t.dp(14f)
        val h = rowHeightPx * 1.15f
        val left = (r.centerX() - w / 2f).coerceIn(0f, width - w)
        val top = r.top - h - t.dp(4f)
        keyPaint.color = 0x55000000
        canvas.drawRoundRect(left, top + t.dp(3f), left + w, top + h + t.dp(3f), radius + t.dp(4f), radius + t.dp(4f), keyPaint)
        keyPaint.color = t.key
        canvas.drawRoundRect(left, top, left + w, top + h, radius + t.dp(4f), radius + t.dp(4f), keyPaint)
        textPaint.typeface = t.sans; textPaint.textSize = t.dp(30f); textPaint.color = t.keyInk
        canvas.drawText(labelOf(k), left + w / 2f, top + h / 2f - (textPaint.ascent() + textPaint.descent()) / 2, textPaint)
    }

    private fun drawAlternates(canvas: Canvas, t: KeyboardTheme) {
        val r = altRect
        keyPaint.color = 0x66000000
        canvas.drawRoundRect(r.left, r.top + t.dp(3f), r.right, r.bottom + t.dp(3f), radius + t.dp(2f), radius + t.dp(2f), keyPaint)
        keyPaint.color = t.key
        canvas.drawRoundRect(r, radius + t.dp(2f), radius + t.dp(2f), keyPaint)
        val cell = r.width() / altKeys.size
        altKeys.forEachIndexed { i, s ->
            val cx = r.left + cell * (i + 0.5f)
            if (i == altIndex) {
                keyPaint.color = t.accent
                canvas.drawRoundRect(r.left + cell * i + t.dp(3f), r.top + t.dp(3f), r.left + cell * (i + 1) - t.dp(3f), r.bottom - t.dp(3f), radius, radius, keyPaint)
            }
            val color = if (i == altIndex) t.onAccent else t.keyInk
            if (s == "emoji") drawIcon(canvas, "emoji", cx, r.centerY(), t.dp(22f), color)
            else {
                textPaint.typeface = t.sans; textPaint.textSize = if (s.length > 2) t.dp(14f) else t.dp(21f); textPaint.color = color
                canvas.drawText(s, cx, r.centerY() - (textPaint.ascent() + textPaint.descent()) / 2, textPaint)
            }
        }
    }

    /** The trail tapers from thin and faint at the start to solid at the finger, with a dot under it. */
    private fun drawTrail(canvas: Canvas, t: KeyboardTheme) {
        val fade = if (mode == Mode.GESTURE) 1f else {
            val f = 1f - (SystemClock.uptimeMillis() - trailFadeStart) / TRAIL_FADE_MS.toFloat()
            if (f <= 0f) { trailFadeStart = 0; gesturePoints.clear(); return }
            postInvalidateOnAnimation()
            f
        }
        val pts = gesturePoints
        val n = pts.size
        val start = max(0, n - TRAIL_MAX_POINTS)
        val chunk = max(2, (n - start) / 24)
        var i = start
        while (i < n - 1) {
            val end = min(n - 1, i + chunk)
            val p = Path()
            p.moveTo(pts[i].x, pts[i].y)
            for (j in i + 1..end) p.lineTo(pts[j].x, pts[j].y)
            val tt = (end - start).toFloat() / max(1, n - 1 - start)
            trailPaint.color = t.trail
            trailPaint.alpha = ((0.15f + 0.85f * tt) * 255 * fade).toInt()
            trailPaint.strokeWidth = t.dp(1.5f + 4.5f * tt)
            canvas.drawPath(p, trailPaint)
            i = end
        }
        if (mode == Mode.GESTURE) {
            val e = pts[n - 1]
            keyPaint.color = t.trail
            keyPaint.alpha = 40
            canvas.drawCircle(e.x, e.y, t.dp(13f), keyPaint)
            keyPaint.alpha = 255
            canvas.drawCircle(e.x, e.y, t.dp(5f), keyPaint)
        }
    }

    companion object {
        const val LONG_PRESS_MS = 380L
        const val REPEAT_DELAY_MS = 400L
        const val REPEAT_START_MS = 100L
        const val REPEAT_MIN_MS = 28L
        const val TRAIL_FADE_MS = 220L
        const val TRAIL_MAX_POINTS = 400
        /** Distance (in key widths) a finger must travel from a letter before it counts as a swipe. */
        const val GESTURE_START = 0.75f
    }
}
