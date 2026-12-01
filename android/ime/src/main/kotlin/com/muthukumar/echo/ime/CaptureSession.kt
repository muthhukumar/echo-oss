package com.muthukumar.echo.ime

import android.view.inputmethod.InputConnection
import com.muthukumar.echo.capture.CaptureTracker
import com.muthukumar.echo.engine.ImeAction

/**
 * Connects the [CaptureTracker] to the focused field. Keeps a copy of the field's text up to date
 * without touching the typing path: a read happens [SHADOW_DELAY_MS] after the last key, while the
 * user pauses, never during a key press. At the moment a message is finished the freshest copy is
 * used: a read just before the action key fires, or the keyboard's own cache of the text when the
 * app clears the field (by then the text is gone).
 *
 * Main thread only.
 */
class CaptureSession(
    private val connection: () -> InputConnection?,
    private val cache: () -> String?,
    private val timer: Timer,
    clock: () -> Long,
    emit: (CaptureTracker.Capture) -> Unit,
) {
    /** Delayed work on the main thread (a Handler in the keyboard, a manual clock in tests). */
    interface Timer {
        fun post(r: Runnable, delayMs: Long)
        fun cancel(r: Runnable)
    }

    val tracker = CaptureTracker(clock, emit)
    /** Text after the cursor was empty at the last read, so the keyboard's cache is the whole field. */
    private var cursorAtEnd = true
    private val refresh = Runnable { readShadow() }
    /** The keyboard's last change to the field was a delete. */
    private var lastWasDelete = false

    val active: Boolean get() = tracker.allowed

    fun start(appId: String, allowed: Boolean, restarting: Boolean) {
        timer.cancel(refresh)
        tracker.start(appId, allowed, restarting) { readField() }
        lastWasDelete = false
        cursorAtEnd = true
    }

    fun setAllowed(allowed: Boolean) {
        if (allowed != tracker.allowed) tracker.setAllowed(allowed)
    }

    /** The keyboard put text in the field. */
    fun onTyped() {
        if (!tracker.allowed) return
        lastWasDelete = false
        tracker.onTyped()
        schedule()
    }

    /** The keyboard deleted text. */
    fun onDeleted() {
        if (!tracker.allowed) return
        lastWasDelete = true
        tracker.onOwnDelete()
        schedule()
    }

    /** The action key, before the input controller acts on it. */
    fun onActionKey(action: ImeAction) {
        if (action in CAPTURE_ACTIONS) beforeAction() else onTyped()
    }

    private fun beforeAction() {
        if (!tracker.wantsShadow) return
        timer.cancel(refresh)
        tracker.onAction(readField())
    }

    /**
     * A selection update. [controllerUpdate] passes it to the input controller and says whether the
     * keyboard caused it; one it didn't cause may mean the app changed the text. The keyboard's copy
     * of the text is taken first, because an update it didn't cause drops that copy.
     */
    fun onSelectionUpdate(newStart: Int, newEnd: Int, controllerUpdate: () -> Boolean) {
        val cached = if (tracker.wantsShadow) cache() else null
        val ours = controllerUpdate()
        if (!tracker.wantsShadow || ours) return
        // If the field is now empty, the app cleared it (a chat app's send button).
        useCache(cached)
        if (newStart == 0 && newEnd == 0) {
            val ic = connection() ?: return
            val after = ic.getTextAfterCursor(1, 0)
            val before = ic.getTextBeforeCursor(1, 0)
            if (after != null && before != null && after.isEmpty() && before.isEmpty()) {
                timer.cancel(refresh)
                tracker.onFieldEmptied()
                return
            }
        }
        schedule()
    }

    fun finish() {
        timer.cancel(refresh)
        if (tracker.wantsShadow) useCache(cache())
        tracker.onFinish()
    }

    private fun schedule() {
        timer.cancel(refresh)
        timer.post(refresh, SHADOW_DELAY_MS)
    }

    /** The keyboard's own copy of the text before the cursor is fresher, when it is the whole field. */
    private fun useCache(c: String?) {
        if (cursorAtEnd && !c.isNullOrBlank()) tracker.onShadow(c)
    }

    private fun readShadow() {
        if (!tracker.wantsShadow) return
        val text = readField() ?: return
        when {
            text.isNotEmpty() -> tracker.onShadow(text)
            // Found empty some time after the user's own deletes: they emptied it. (An app clearing
            // the field is seen at once through the selection update, not here.)
            lastWasDelete -> tracker.onOwnCleared()
            else -> tracker.onFieldEmptied()
        }
    }

    /** The field's text around the cursor, up to [MAX_CHARS] each side; null when it can't be read. */
    private fun readField(): String? {
        val ic = connection() ?: return null
        val before = ic.getTextBeforeCursor(MAX_CHARS, 0) ?: return null
        val selected = ic.getSelectedText(0) ?: ""
        val after = ic.getTextAfterCursor(MAX_CHARS, 0) ?: ""
        cursorAtEnd = after.isEmpty() && selected.isEmpty()
        return buildString(before.length + selected.length + after.length) { append(before); append(selected); append(after) }
    }

    companion object {
        const val SHADOW_DELAY_MS = 400L
        const val MAX_CHARS = 5_000
        /** Action keys that send or submit what was typed; Next/Previous move on (focus loss captures those). */
        val CAPTURE_ACTIONS = setOf(ImeAction.SEND, ImeAction.GO, ImeAction.SEARCH, ImeAction.DONE)
    }
}
