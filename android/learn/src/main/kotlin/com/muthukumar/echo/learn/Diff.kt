package com.muthukumar.echo.learn

/**
 * Word-level diff between what I wrote and a correction, for the red-pen highlights: deleted words
 * (crimson, struck through) and inserted words (green, underlined). Punctuation marks are their own
 * tokens so "deck," → "deck?" marks only the mark. Comparison is case-sensitive so "i" → "I" shows.
 */
object Diff {
    enum class Op { SAME, DEL, INS }

    /** `text` includes the whitespace before it, so joining all segments' text rebuilds a sentence. */
    data class Segment(val op: Op, val text: String)

    private val TOKEN = Regex("""\s*(?:[\p{L}\p{N}]+(?:['’][\p{L}\p{N}]+)*|\S)""")

    fun tokens(s: String): List<String> = TOKEN.findAll(s).map { it.value }.toList()

    fun words(a: String, b: String): List<Segment> {
        val x = tokens(a)
        val y = tokens(b)
        val xs = x.map { it.trim() }
        val ys = y.map { it.trim() }
        // LCS table on trimmed tokens.
        val n = xs.size
        val m = ys.size
        val l = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) for (j in m - 1 downTo 0) {
            l[i][j] = if (xs[i] == ys[j]) l[i + 1][j + 1] + 1 else maxOf(l[i + 1][j], l[i][j + 1])
        }
        val out = ArrayList<Segment>()
        var i = 0
        var j = 0
        // Deletions before insertions in each changed run, so "a b" → "c" reads as ~~a b~~ c.
        val dels = StringBuilder()
        val ins = StringBuilder()
        fun flush() {
            if (dels.isNotEmpty()) out += Segment(Op.DEL, dels.toString()).also { dels.clear() }
            if (ins.isNotEmpty()) out += Segment(Op.INS, ins.toString()).also { ins.clear() }
        }
        while (i < n || j < m) {
            when {
                i < n && j < m && xs[i] == ys[j] -> { flush(); out += Segment(Op.SAME, y[j]); i++; j++ }
                j < m && (i == n || l[i][j + 1] >= l[i + 1][j]) -> { ins.append(spaced(y[j], ins.isEmpty() && dels.isEmpty(), j)); j++ }
                else -> { dels.append(spaced(x[i], dels.isEmpty(), i)); i++ }
            }
        }
        flush()
        return merge(out)
    }

    /** The first token of a run keeps its leading space unless it is the very first token. */
    private fun spaced(tok: String, first: Boolean, index: Int) = if (first && index == 0) tok.trimStart() else tok

    private fun merge(segs: List<Segment>): List<Segment> {
        val out = ArrayList<Segment>()
        for (s in segs) {
            val last = out.lastOrNull()
            if (last != null && last.op == s.op) out[out.size - 1] = Segment(s.op, last.text + s.text) else out += s
        }
        return out
    }

    fun hasChanges(a: String, b: String) = words(a, b).any { it.op != Op.SAME }
}
