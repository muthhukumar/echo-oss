package com.muthukumar.echo.ime

/** An in-memory text field that behaves like InputConnection for the controller's purposes. */
class FakeEditor : Editor {
    val text = StringBuilder()
    var selA = 0
    var selB = 0
    private var compStart = -1
    private var compEnd = -1
    val actions = ArrayList<Int>()
    var enters = 0

    val composing: String? get() = if (compStart >= 0) text.substring(compStart, compEnd) else null
    override fun toString() = text.toString()

    /** Like Compose text fields: inside a batch, reads see the text as it was when the batch began. */
    private var snapshot: Triple<String, Int, Int>? = null
    private var depth = 0

    override fun textBefore(n: Int): CharSequence {
        val (t, a, _) = snapshot ?: Triple(text.toString(), selA, selB)
        return t.substring(maxOf(0, a - n), a)
    }
    override fun textAfter(n: Int): CharSequence {
        val (t, _, b) = snapshot ?: Triple(text.toString(), selA, selB)
        return t.substring(b, minOf(t.length, b + n))
    }
    override fun selectedText(): CharSequence? {
        val (t, a, b) = snapshot ?: Triple(text.toString(), selA, selB)
        return if (a < b) t.substring(a, b) else null
    }

    override fun setComposing(text: String) {
        val (a, b) = if (compStart >= 0) compStart to compEnd else selA to selB
        this.text.replace(a, b, text)
        compStart = a; compEnd = a + text.length
        if (text.isEmpty()) { compStart = -1; compEnd = -1 }
        selA = a + text.length; selB = selA
    }

    override fun finishComposing() { compStart = -1; compEnd = -1 }

    override fun commit(text: String) {
        val (a, b) = if (compStart >= 0) compStart to compEnd else selA to selB
        this.text.replace(a, b, text)
        compStart = -1; compEnd = -1
        selA = a + text.length; selB = selA
    }

    override fun deleteBefore(n: Int) {
        val a = maxOf(0, selA - n)
        text.delete(a, selA)
        selB -= selA - a; selA = a
    }

    override fun setSelection(start: Int, end: Int) { selA = start; selB = end }

    /** CAP_SENTENCES: capital at the start or after . ! ? and a space. */
    override fun capsMode(): Int {
        val t = text.substring(maxOf(0, selA - 10), selA)
        val trimmed = t.trimEnd()
        return if (trimmed.isEmpty() || (trimmed.last() in ".!?" && t.endsWith(" "))) 1 else 0
    }

    override fun performEditorAction(actionId: Int) { actions += actionId }
    override fun sendEnter() { enters++ }
    override fun sendArrow(right: Boolean) { selA = (selA + if (right) 1 else -1).coerceIn(0, text.length); selB = selA }
    override fun beginBatch() { if (depth++ == 0) snapshot = Triple(text.toString(), selA, selB) }
    override fun endBatch() { if (--depth == 0) snapshot = null }
}
