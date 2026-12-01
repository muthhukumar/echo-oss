package com.muthukumar.echo.ime.view

import android.annotation.SuppressLint
import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.muthukumar.echo.ime.KeyboardTheme

/**
 * Replaces the strip while searching emoji: the query on the left (typed with the normal keys),
 * matching emoji scrolling on the right, and ✕ to go back to the emoji panel.
 */
@SuppressLint("ViewConstructor")
class EmojiSearchBar(context: Context, private val onEmoji: (String) -> Unit, private val onClose: () -> Unit) : LinearLayout(context) {
    private val query = TextView(context)
    private val results = LinearLayout(context)
    private val scroll = HorizontalScrollView(context)
    private val close = TextView(context)
    private var theme: KeyboardTheme? = null

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        close.text = "✕"
        close.gravity = Gravity.CENTER
        close.setOnClickListener { onClose() }
        addView(close, LayoutParams(dp(44), LayoutParams.MATCH_PARENT))
        query.gravity = Gravity.CENTER_VERTICAL
        query.maxLines = 1
        addView(query, LayoutParams(dp(110), LayoutParams.MATCH_PARENT))
        scroll.isHorizontalScrollBarEnabled = false
        results.orientation = HORIZONTAL
        scroll.addView(results)
        addView(scroll, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
    }

    fun bind(t: KeyboardTheme) {
        theme = t
        setBackgroundColor(t.kbBg)
        close.setTextColor(t.keyInk2); close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        query.setTextColor(t.keyInk); query.typeface = t.sans; query.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
    }

    fun show(q: String, found: List<String>) {
        val t = theme ?: return
        query.text = if (q.isEmpty()) "Search emoji" else "$q▏"
        query.setTextColor(if (q.isEmpty()) t.keyInk3 else t.keyInk)
        results.removeAllViews()
        for (e in found) {
            results.addView(TextView(context).apply {
                text = e; gravity = Gravity.CENTER; setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
                setOnClickListener { onEmoji(e) }
            }, LayoutParams(dp(46), LayoutParams.MATCH_PARENT))
        }
        scroll.scrollTo(0, 0)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
