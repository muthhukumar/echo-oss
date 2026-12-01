package com.muthukumar.echo.capture

/**
 * Decides **when** a message is finished, for one focused field at a time. An entry is the final
 * text of a message, captured on one of three triggers:
 *
 * 1. [onAction]: the keyboard's action key (Send, Go, Search, Done) — the field's text just before
 *    the action fires.
 * 2. [onFieldEmptied]: the app cleared the field (chat apps do this when you tap their own send
 *    button). The text is gone by then, so the last known copy ([onShadow]) is captured.
 * 3. [onFinish]: the field lost focus while it still held text.
 *
 * Only text the user typed with this keyboard in this field counts ([onTyped]): pre-filled text, or
 * text left in a search box after it was already captured, is never captured again. Fields and apps
 * where capture isn't allowed never capture at all.
 *
 * The keyboard drives this from the main thread; [emit] receives each finished message.
 */
class CaptureTracker(
    private val clock: () -> Long,
    private val emit: (Capture) -> Unit,
) {
    enum class Trigger { ACTION, CLEARED, FOCUS_LOST }

    data class Capture(val text: String, val appId: String, val trigger: Trigger)

    /** Whether this field may be captured from (privacy rules, denylist, pause). */
    var allowed = false
        private set
    var appId = ""
        private set
    /** The user typed in this field since the last capture. */
    var typed = false
        private set
    /** The last known full text of the field. */
    var shadow = ""
        private set
    private var lastOwnDeleteAt = Long.MIN_VALUE / 2

    /** Whether it's worth keeping [shadow] up to date (reads cost a binder call). */
    val wantsShadow: Boolean get() = allowed && typed

    /**
     * A field got focus. [restarting] is Android's restart of the same field (some apps restart
     * input instead of clearing the field after sending); [readText] reads the field's text now.
     */
    fun start(appId: String, allowed: Boolean, restarting: Boolean, readText: () -> String?) {
        val sameField = restarting && appId == this.appId
        if (sameField && wantsShadow && shadow.isNotBlank()) {
            val now = readText()
            if (now != null && now.isBlank()) {
                capture(shadow, Trigger.CLEARED)
            } else if (now != null) {
                // Still the same draft: keep going.
                shadow = now
                this.allowed = allowed
                if (!allowed) typed = false
                return
            }
        }
        this.appId = appId
        this.allowed = allowed
        typed = false
        shadow = ""
    }

    /** Capture was switched on or off (pause, settings) while the field has focus. */
    fun setAllowed(allowed: Boolean) {
        this.allowed = allowed
        if (!allowed) { typed = false; shadow = "" }
    }

    /** The keyboard put text into the field (keys, swipe, suggestion, emoji, paste). */
    fun onTyped() {
        if (allowed) typed = true
    }

    /** The keyboard deleted text (backspace, cut, deleting a selection). */
    fun onOwnDelete() {
        lastOwnDeleteAt = clock()
    }

    /** A fresh read of the whole field. */
    fun onShadow(text: String) {
        if (allowed) shadow = text
    }

    /** The action key was pressed; [text] is the field read just before the action fires. */
    fun onAction(text: String?) {
        capture(text ?: shadow, Trigger.ACTION)
    }

    /** The keyboard emptied the field itself (deleted everything): not a message. */
    fun onOwnCleared() {
        shadow = ""
    }

    /** The field is now empty and the keyboard didn't empty it. */
    fun onFieldEmptied() {
        if (clock() - lastOwnDeleteAt < OWN_DELETE_WINDOW_MS) {
            shadow = ""
            return
        }
        capture(shadow, Trigger.CLEARED)
        shadow = ""
    }

    /** The field lost focus. */
    fun onFinish() {
        capture(shadow, Trigger.FOCUS_LOST)
        typed = false
        shadow = ""
    }

    private fun capture(text: String, trigger: Trigger) {
        if (!allowed || !typed || text.isBlank()) return
        typed = false
        shadow = text
        emit(Capture(text, appId, trigger))
    }

    companion object {
        /** A field that empties this soon after our own delete was emptied by us. */
        const val OWN_DELETE_WINDOW_MS = 1_000L
    }
}
