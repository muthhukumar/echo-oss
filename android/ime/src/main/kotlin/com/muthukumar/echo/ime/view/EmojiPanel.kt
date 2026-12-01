package com.muthukumar.echo.ime.view

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Paint
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.muthukumar.echo.ime.KeyboardTheme

/** The emoji list from assets/emoji/emoji.tsv, filtered to what this phone can draw. */
class EmojiData(val all: List<Emoji>) {
    data class Emoji(val group: String, val text: String, val name: String)

    val groups: List<String> = all.map { it.group }.distinct()

    fun search(query: String, limit: Int = 40): List<Emoji> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        val starts = all.filter { e -> e.name.split(' ', '-').any { it.startsWith(q) } }
        val contains = all.filter { it.name.contains(q) && it !in starts }
        return (starts + contains).take(limit)
    }

    companion object {
        fun load(context: Context): EmojiData {
            val paint = Paint()
            val list = context.assets.open("emoji/emoji.tsv").bufferedReader().useLines { lines ->
                lines.mapNotNull { line ->
                    val p = line.split('\t')
                    if (p.size == 3 && paint.hasGlyph(p[1])) Emoji(p[0], p[1], p[2]) else null
                }.toList()
            }
            return EmojiData(list)
        }
    }
}

/**
 * Emoji panel: a scrolling grid with category tabs, recently used first, and a search button
 * that switches the keyboard into emoji search (typed letters filter the strip).
 */
@SuppressLint("ViewConstructor")
class EmojiPanel(
    context: Context,
    private val data: EmojiData,
    private val recents: () -> List<String>,
    private val onEmoji: (String) -> Unit,
    private val onBackspace: () -> Unit,
    private val onSearch: () -> Unit,
    private val onClose: () -> Unit,
) : LinearLayout(context) {

    private var theme: KeyboardTheme? = null
    private val grid = RecyclerView(context)
    private val tabs = LinearLayout(context)
    private val adapter = Adapter()
    private var sectionStart = mapOf<String, Int>()

    init {
        orientation = VERTICAL
        grid.layoutManager = GridLayoutManager(context, COLUMNS).apply {
            spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int) = if (adapter.isHeader(position)) COLUMNS else 1
            }
        }
        grid.adapter = adapter
        grid.itemAnimator = null
        addView(grid, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        tabs.orientation = HORIZONTAL
        tabs.gravity = Gravity.CENTER_VERTICAL
        addView(tabs, LayoutParams(LayoutParams.MATCH_PARENT, dp(44)))
    }

    fun bind(t: KeyboardTheme) {
        theme = t
        setBackgroundColor(t.kbBg)
        rebuild()
    }

    /** Refresh recents each time the panel opens. */
    fun rebuild() {
        val t = theme ?: return
        val items = ArrayList<Any>()
        val starts = HashMap<String, Int>()
        val rec = recents()
        if (rec.isNotEmpty()) { starts["recent"] = items.size; items += Header("Recently used"); items.addAll(rec) }
        for (g in data.groups) {
            starts[g] = items.size
            items += Header(TITLES[g] ?: g)
            items.addAll(data.all.filter { it.group == g }.map { it.text })
        }
        sectionStart = starts
        adapter.items = items
        adapter.notifyDataSetChanged()
        grid.scrollToPosition(0)
        buildTabs(t)
    }

    private fun buildTabs(t: KeyboardTheme) {
        tabs.removeAllViews()
        tabs.setBackgroundColor(t.kbBg)
        fun tab(label: String, weight: Float = 1f, size: Float = 18f, color: Int = t.keyInk, click: () -> Unit) {
            val v = TextView(context).apply {
                text = label; gravity = Gravity.CENTER; setTextColor(color)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, size); typeface = t.sans
                setOnClickListener { click() }
            }
            tabs.addView(v, LayoutParams(0, LayoutParams.MATCH_PARENT, weight))
        }
        tab("ABC", 1.4f, 13f) { onClose() }
        tab("⌕", 1f, 20f, t.keyInk2) { onSearch() }
        val order = listOf("recent") + data.groups
        for (g in order) if (g in sectionStart) tab(ICONS[g] ?: "•") {
            (grid.layoutManager as GridLayoutManager).scrollToPositionWithOffset(sectionStart.getValue(g), 0)
        }
        tab("⌫", 1.4f, 18f, t.keyInk2) { onBackspace() }
    }

    private data class Header(val title: String)

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private inner class Adapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        var items: List<Any> = emptyList()
        fun isHeader(p: Int) = items.getOrNull(p) is Header
        override fun getItemCount() = items.size
        override fun getItemViewType(position: Int) = if (isHeader(position)) 1 else 0
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val t = theme!!
            val tv = TextView(parent.context).apply {
                gravity = if (viewType == 1) Gravity.START or Gravity.BOTTOM else Gravity.CENTER
                if (viewType == 1) {
                    setTextColor(t.keyInk3); setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f); typeface = t.sans
                    letterSpacing = 0.08f
                    setPadding(dp(12), dp(10), 0, dp(4))
                } else {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
                    setTextColor(t.keyInk)
                }
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, if (viewType == 1) dp(30) else dp(46))
            }
            return object : RecyclerView.ViewHolder(tv) {}
        }
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val tv = holder.itemView as TextView
            when (val item = items[position]) {
                is Header -> { tv.text = item.title.uppercase(); tv.setOnClickListener(null) }
                is String -> { tv.text = item; tv.setOnClickListener { onEmoji(item) } }
            }
        }
    }

    companion object {
        const val COLUMNS = 8
        val TITLES = mapOf("smileys" to "Smileys and emotion", "people" to "People and body", "nature" to "Animals and nature",
            "food" to "Food and drink", "travel" to "Travel and places", "activities" to "Activities and sport", "objects" to "Objects and things",
            "symbols" to "Symbols and signs", "flags" to "Flags of the world")
        val ICONS = mapOf("recent" to "🕘", "smileys" to "🙂", "people" to "👋", "nature" to "🌿", "food" to "🍜",
            "travel" to "🚗", "activities" to "⚽", "objects" to "💡", "symbols" to "♥", "flags" to "🏳")
    }
}

/**
 * Fill a FrameLayout with one child (helper for the panel container). The old panel goes at once
 * and the new one fades in over Motion.FAST, so switching keys ↔ emoji ↔ clipboard doesn't flash.
 */
internal fun FrameLayout.show(v: View) {
    val wasVisible = v.visibility == View.VISIBLE
    for (i in 0 until childCount) getChildAt(i).visibility = if (getChildAt(i) === v) View.VISIBLE else View.GONE
    if (wasVisible || !android.animation.ValueAnimator.areAnimatorsEnabled()) return
    v.animate().cancel()
    v.alpha = 0f
    v.animate().alpha(1f).setDuration(com.muthukumar.echo.designsystem.Motion.FAST.toLong())
        .setInterpolator(android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)).start()
}
