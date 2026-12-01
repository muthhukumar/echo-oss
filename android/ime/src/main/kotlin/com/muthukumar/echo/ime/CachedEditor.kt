package com.muthukumar.echo.ime

import android.text.InputType
import android.text.TextUtils
import android.view.inputmethod.InputConnection

/**
 * [Editor] on an InputConnection that keeps its own copy of the text before the cursor, so the
 * typing path makes no synchronous calls into the app (each one is a binder round trip that can
 * cost several milliseconds). Same idea as LatinIME's RichInputConnection.
 *
 * The copy is updated from our own edits. Selection updates from the app are checked against the
 * cursor positions our edits produced; anything else (the user tapped elsewhere, the app changed
 * the text) drops the copy, and the next read fetches the truth once.
 */
class CachedEditor(
    private val connection: () -> InputConnection?,
    private val inputType: () -> Int,
    private val sendKey: (Int) -> Unit,
) : Editor {
    private val before = StringBuilder()
    private var valid = false
    /** [before] holds everything from the start of the field. */
    private var complete = false
    private var composingLen = 0
    /** Absolute cursor after our last edit; -1 when unknown. */
    private var cursor = -1
    private val recent = ArrayDeque<Int>()
    private var hasSelection = false

    /** A new field (or a restart): forget everything. */
    fun reset(selStart: Int, selEnd: Int) {
        valid = false
        composingLen = 0
        cursor = selStart
        hasSelection = selEnd > selStart
        recent.clear()
        if (selStart >= 0) recent += selStart
    }

    override fun matchesOwnEdits(newStart: Int, newEnd: Int): Boolean {
        hasSelection = newEnd > newStart
        val i = recent.indexOf(newStart)
        if (i >= 0 && newStart == newEnd) {
            repeat(i) { recent.removeFirst() }
            return true
        }
        valid = false
        composingLen = 0
        cursor = newStart
        recent.clear()
        recent += newStart
        return false
    }

    override fun textAfter(n: Int): CharSequence? = connection()?.getTextAfterCursor(n, 0)

    override fun textBefore(n: Int): CharSequence? {
        if (!valid || (before.length < n && !complete)) reload(maxOf(n, READ_AHEAD))
        if (!valid) return null
        return before.substring(maxOf(0, before.length - n))
    }

    private fun reload(n: Int) {
        val t = connection()?.getTextBeforeCursor(n, 0)
        before.setLength(0)
        if (t == null) { valid = false; return }
        before.append(t)
        complete = t.length < n
        valid = true
    }

    /** The whole field's text up to the cursor, if the cache holds all of it (no binder call). */
    fun snapshot(): String? = if (valid && complete) before.toString() else null

    override fun selectedText(): CharSequence? = if (hasSelection) connection()?.getSelectedText(0) else null

    override fun setComposing(text: String) {
        connection()?.setComposingText(text, 1)
        replaceTail(text)
        composingLen = text.length
    }

    override fun finishComposing() {
        connection()?.finishComposingText()
        composingLen = 0
    }

    override fun commit(text: String) {
        connection()?.commitText(text, 1)
        replaceTail(text)
        composingLen = 0
        hasSelection = false
    }

    override fun deleteBefore(n: Int) {
        val ic = connection() ?: return
        if (valid && before.isEmpty() && complete) return
        ic.deleteSurroundingText(n, 0)
        if (valid) {
            if (before.length >= n) before.setLength(before.length - n) else if (complete) before.setLength(0) else valid = false
        }
        if (cursor >= 0) push((cursor - n).coerceAtLeast(0))
    }

    override fun setSelection(start: Int, end: Int) {
        connection()?.setSelection(start, end)
        valid = false
        composingLen = 0
        hasSelection = end > start
        push(start)
    }

    override fun capsMode(): Int {
        val modes = inputType() and (InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_CAP_WORDS or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        if (modes == 0) return 0
        val t = textBefore(READ_AHEAD) ?: return connection()?.getCursorCapsMode(inputType()) ?: 0
        return TextUtils.getCapsMode(t, t.length, modes)
    }

    override fun performEditorAction(actionId: Int) { connection()?.performEditorAction(actionId); unknown() }
    override fun sendEnter() { sendKey(android.view.KeyEvent.KEYCODE_ENTER); unknown() }
    override fun sendArrow(right: Boolean) {
        sendKey(if (right) android.view.KeyEvent.KEYCODE_DPAD_RIGHT else android.view.KeyEvent.KEYCODE_DPAD_LEFT); unknown()
    }
    override fun beginBatch() { connection()?.beginBatchEdit() }
    override fun endBatch() { connection()?.endBatchEdit() }

    /** After an action we can't model (key events, editor actions): re-read next time. */
    private fun unknown() {
        valid = false
        composingLen = 0
        cursor = -1
        recent.clear()
    }

    private fun replaceTail(text: String) {
        val newCursor = if (cursor >= 0) cursor - composingLen + text.length else -1
        if (valid) {
            if (before.length >= composingLen) before.setLength(before.length - composingLen) else valid = false
            before.append(text)
            if (before.length > MAX_CACHE) { before.delete(0, before.length - MAX_CACHE); complete = false }
        }
        if (newCursor >= 0) push(newCursor) else cursor = -1
    }

    private fun push(c: Int) {
        cursor = c
        recent += c
        while (recent.size > 64) recent.removeFirst()
    }

    companion object {
        const val READ_AHEAD = 400
        const val MAX_CACHE = 2_000
    }
}
