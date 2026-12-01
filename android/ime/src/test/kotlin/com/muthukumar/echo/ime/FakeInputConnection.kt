package com.muthukumar.echo.ime

import android.view.inputmethod.InputConnection
import java.lang.reflect.Proxy

/**
 * An app's text field behind an [InputConnection], for JVM tests. Edits apply at once; selection
 * updates are queued like Android's asynchronous onUpdateSelection and delivered by [flush].
 * [onEditorAction] is what the app does when the action key fires (a chat app sends and clears).
 */
class FakeInputConnection {
    val text = StringBuilder()
    var selStart = 0
    var selEnd = 0
    private var composeStart = -1
    private var composeEnd = -1
    private var batch = 0
    private val queued = ArrayDeque<Pair<Int, Int>>()
    var onSelectionUpdate: (Int, Int, Int, Int) -> Unit = { _, _, _, _ -> }
    var onEditorAction: (Int) -> Unit = {}
    val editorActions = ArrayList<Int>()

    /** The app replaces the field's content itself (e.g. its own send button clears it). */
    fun appSetText(t: String) {
        text.setLength(0); text.append(t)
        selStart = t.length; selEnd = t.length
        composeStart = -1; composeEnd = -1
        changed()
    }

    /** The user taps somewhere in the field. */
    fun userMoveCursor(pos: Int) {
        selStart = pos; selEnd = pos
        composeStart = -1; composeEnd = -1
        changed()
    }

    /** Deliver queued selection updates, like the app's main loop would. */
    fun flush() {
        while (queued.isNotEmpty()) {
            val (s, e) = queued.removeFirst()
            onSelectionUpdate(s, e, composeStart, composeEnd)
        }
    }

    private fun changed() { if (batch == 0) queued += selStart to selEnd }

    private fun replace(start: Int, end: Int, t: CharSequence) {
        text.replace(start, end, t.toString())
        selStart = start + t.length; selEnd = selStart
    }

    val connection: InputConnection = Proxy.newProxyInstance(
        InputConnection::class.java.classLoader, arrayOf(InputConnection::class.java),
    ) { _, method, args ->
        when (method.name) {
            "getTextBeforeCursor" -> { val n = args[0] as Int; text.substring(maxOf(0, selStart - n), selStart) }
            "getTextAfterCursor" -> { val n = args[0] as Int; text.substring(selEnd, minOf(text.length, selEnd + n)) }
            "getSelectedText" -> if (selEnd > selStart) text.substring(selStart, selEnd) else null
            "setComposingText" -> {
                val t = args[0] as CharSequence
                val (s, e) = if (composeStart >= 0) composeStart to composeEnd else selStart to selEnd
                replace(s, e, t)
                composeStart = s; composeEnd = s + t.length
                if (t.isEmpty()) { composeStart = -1; composeEnd = -1 }
                changed(); true
            }
            "commitText" -> {
                val t = args[0] as CharSequence
                val (s, e) = if (composeStart >= 0) composeStart to composeEnd else selStart to selEnd
                replace(s, e, t)
                composeStart = -1; composeEnd = -1
                changed(); true
            }
            "finishComposingText" -> { composeStart = -1; composeEnd = -1; true }
            "deleteSurroundingText" -> {
                val n = args[0] as Int
                val s = maxOf(0, selStart - n)
                text.delete(s, selStart)
                selStart = s; selEnd = s
                composeStart = -1; composeEnd = -1
                changed(); true
            }
            "setSelection" -> { selStart = args[0] as Int; selEnd = args[1] as Int; changed(); true }
            "beginBatchEdit" -> { batch++; true }
            "endBatchEdit" -> { batch--; changed(); true }
            "performEditorAction" -> { editorActions += args[0] as Int; onEditorAction(args[0] as Int); true }
            "getCursorCapsMode" -> 0
            "sendKeyEvent", "performContextMenuAction", "clearMetaKeyStates", "reportFullscreenMode", "requestCursorUpdates" -> true
            else -> when (method.returnType) {
                Boolean::class.javaPrimitiveType -> false
                Int::class.javaPrimitiveType -> 0
                else -> null
            }
        }
    } as InputConnection
}
