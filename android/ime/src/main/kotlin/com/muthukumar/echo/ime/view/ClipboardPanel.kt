package com.muthukumar.echo.ime.view

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.muthukumar.echo.data.db.ClipEntity
import com.muthukumar.echo.ime.KeyboardTheme

/** Clipboard history: tap to paste, pin to keep, ✕ to remove. Unpinned items expire after an hour. */
@SuppressLint("ViewConstructor")
class ClipboardPanel(
    context: Context,
    private val onPaste: (String) -> Unit,
    private val onPin: (Long, Boolean) -> Unit,
    private val onDelete: (Long) -> Unit,
    private val onClearAll: () -> Unit,
    private val onClose: () -> Unit,
) : LinearLayout(context) {

    private var theme: KeyboardTheme? = null
    private val header = LinearLayout(context)
    private val list = RecyclerView(context)
    private val empty = TextView(context)
    private val adapter = Adapter()

    init {
        orientation = VERTICAL
        header.orientation = HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, dp(40)))
        list.layoutManager = LinearLayoutManager(context)
        list.adapter = adapter
        addView(list, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        empty.gravity = Gravity.CENTER
        empty.text = "Copied text shows up here for an hour.\nPin an item to keep it."
        addView(empty, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    fun bind(t: KeyboardTheme) {
        theme = t
        setBackgroundColor(t.kbBg)
        header.removeAllViews()
        fun text(s: String, color: Int, size: Float, weight: Float, click: (() -> Unit)?) = TextView(context).apply {
            text = s; setTextColor(color); setTextSize(TypedValue.COMPLEX_UNIT_SP, size); typeface = t.sans
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), 0, dp(14), 0)
            click?.let { c -> setOnClickListener { c() } }
            header.addView(this, LayoutParams(if (weight > 0) 0 else LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT, weight))
        }
        text("ABC", t.keyInk, 13f, 0f) { onClose() }
        text("CLIPBOARD", t.keyInk3, 11f, 1f, null).letterSpacing = 0.08f
        text("Clear", t.accentInk, 13f, 0f) { onClearAll() }
        empty.setTextColor(t.keyInk3)
        empty.typeface = t.sans
        empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        adapter.notifyDataSetChanged()
    }

    fun submit(items: List<ClipEntity>) {
        adapter.items = items
        adapter.notifyDataSetChanged()
        empty.visibility = if (items.isEmpty()) VISIBLE else GONE
        list.visibility = if (items.isEmpty()) GONE else VISIBLE
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private inner class Adapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        var items: List<ClipEntity> = emptyList()
        override fun getItemCount() = items.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val t = theme!!
            val row = LinearLayout(parent.context).apply {
                orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                background = GradientDrawable().apply { setColor(t.key); cornerRadius = t.dp(10f) }
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    setMargins(dp(8), dp(3), dp(8), dp(3))
                }
            }
            val body = TextView(parent.context).apply {
                setTextColor(t.keyInk); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f); typeface = t.sans
                maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setPadding(dp(12), dp(10), dp(6), dp(10))
            }
            row.addView(body, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            fun action() = TextView(parent.context).apply {
                gravity = Gravity.CENTER; setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f); typeface = t.sans
                row.addView(this, LinearLayout.LayoutParams(dp(44), dp(44)))
            }
            action(); action()
            return object : RecyclerView.ViewHolder(row) {}
        }
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val t = theme!!
            val c = items[position]
            val row = holder.itemView as LinearLayout
            (row.getChildAt(0) as TextView).text = c.text
            row.setOnClickListener { onPaste(c.text) }
            (row.getChildAt(1) as TextView).apply {
                text = if (c.pinned) "★" else "☆"; setTextColor(if (c.pinned) t.accentInk else t.keyInk3)
                setOnClickListener { onPin(c.id, !c.pinned) }
            }
            (row.getChildAt(2) as TextView).apply {
                text = "✕"; setTextColor(t.keyInk3); setOnClickListener { onDelete(c.id) }
            }
        }
    }
}
