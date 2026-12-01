package com.muthukumar.echo.ime

import com.muthukumar.echo.engine.AutocorrectStrength
import com.muthukumar.echo.engine.Candidate
import com.muthukumar.echo.engine.FieldInfo
import com.muthukumar.echo.engine.GestureDecoder
import com.muthukumar.echo.engine.ImeAction
import com.muthukumar.echo.engine.OpenerMode
import com.muthukumar.echo.engine.Openers
import com.muthukumar.echo.engine.Predictor
import com.muthukumar.echo.engine.Suggestions
import com.muthukumar.echo.engine.UserHistory
import java.text.BreakIterator

/** The few text operations the controller needs; the service implements them on InputConnection. */
interface Editor {
    fun textBefore(n: Int): CharSequence?
    /** Text after the cursor, or null when unknown. Read only when the text before it is empty. */
    fun textAfter(n: Int): CharSequence? = null
    fun selectedText(): CharSequence?
    fun setComposing(text: String)
    fun finishComposing()
    fun commit(text: String)
    fun deleteBefore(n: Int)
    fun setSelection(start: Int, end: Int)
    /** Non-zero when the field wants a capital at the cursor (InputConnection.getCursorCapsMode). */
    fun capsMode(): Int
    fun performEditorAction(actionId: Int)
    fun sendEnter()
    fun sendArrow(right: Boolean)
    fun beginBatch()
    fun endBatch()
    /**
     * Whether a selection update is the result of our own edits. Null when the editor can't tell;
     * the controller then treats updates right after its own edits as its own.
     */
    fun matchesOwnEdits(newStart: Int, newEnd: Int): Boolean? = null
}

/**
 * Everything about turning key presses into text: composing, suggestions, autocorrect and its
 * undo, swipe words, shift and auto-caps, double-space period, smart spaces, and learning.
 *
 * Runs on the main thread. Suggestion work is handed to [Host.background] and comes back through
 * [Host.main], so a key press only touches the composing text.
 */
class InputController(private val editor: Editor, private val host: Host) {

    interface Host {
        val predictor: Predictor?
        val gestures: GestureDecoder?
        val autocorrect: AutocorrectStrength
        val autoCapitalize: Boolean
        val doubleSpacePeriod: Boolean
        /** Learning switched off by the user (incognito). */
        val incognito: Boolean
        fun now(): Long
        fun background(job: () -> Unit)
        fun main(job: () -> Unit)
        /** Strip contents: three slots, and whether a word is being typed (else the toolbar may show). */
        fun showSuggestions(slots: List<String>, typing: Boolean, forgettable: Set<String>)
        /** What you usually type first here: the field is empty. Shown in the strip, not the toolbar. */
        fun showOpeners(slots: List<String>) = showSuggestions(slots, false, emptySet())
        val openers: Openers? get() = null
        val openerMode: OpenerMode get() = OpenerMode.OFF
        fun shiftChanged(shifted: Boolean, locked: Boolean)
        /** Timing of slow steps, for the latency log. */
        fun trace(what: String, ms: Long) {}
    }

    /** What happened in this field, for capture (phase 2): typed → corrected pairs and counts. */
    class FieldLog {
        val autocorrections = ArrayList<Pair<String, String>>()
        var backspaces = 0
        var swipedWords = 0
        var tappedWords = 0
        var firstKeyAt = 0L
        var lastKeyAt = 0L
    }

    var field = FieldInfo(FieldInfo.TYPE_CLASS_TEXT)
        private set
    var log = FieldLog()
        private set

    private val composing = StringBuilder()
    private var composingFromGesture = false
    private var shifted = false
    private var capsLock = false
    private var lastShiftAt = 0L
    private var lastSpaceAt = 0L
    /** A space we added by ourselves (after a suggestion or a swipe); punctuation removes it. */
    private var autoSpace = false
    /** After a swiped word the next swipe or letter starts with a space. */
    private var spaceBeforeNext = false
    private var undo: Undo? = null
    private var pendingLearn: Learn? = null
    private val noCorrect = HashSet<String>()
    private var lastSuggestions: Suggestions = Suggestions.EMPTY
    private var suggestSeq = 0
    private var gestureSeq = 0
    private var lastOwnEditAt = 0L
    private var selectWordsAnchor = -1
    /** The field was empty, so what is typed next is an opening ([Openers]). */
    private var openingArmed = false
    /** The field's text from its start, kept up to date while [openingArmed]. */
    private var openingText: String? = null
    private var lastKeyWasDelete = false
    var selStart = -1
        private set
    var selEnd = -1
        private set

    private data class Undo(val typed: String, val corrected: String, val separator: String)
    private data class Learn(val word: String, val prev1: String?, val prev2: String?)

    val isComposing: Boolean get() = composing.isNotEmpty()

    // ---- field lifecycle ----

    fun start(info: FieldInfo, selStart: Int, selEnd: Int) {
        flushLearn()
        recordOpening()
        lastKeyWasDelete = false
        field = info
        log = FieldLog()
        composing.clear()
        composingFromGesture = false
        undo = null
        autoSpace = false
        spaceBeforeNext = false
        noCorrect.clear()
        capsLock = false
        this.selStart = selStart
        this.selEnd = selEnd
        updateCaps()
        refreshSuggestions()
    }

    fun finish() {
        if (composing.isNotEmpty()) {
            val w = composing.toString()
            editor.finishComposing()
            queueLearn(w, context(w.length))
            composing.clear()
        }
        flushLearn()
        recordOpening()
    }

    /**
     * Selection changes that arrive right after our own edits are ours. Anything else means the user
     * moved the cursor or the app changed the text: drop the composing word and the undo state.
     */
    fun onSelectionUpdate(newStart: Int, newEnd: Int, candidatesStart: Int, candidatesEnd: Int): Boolean {
        selStart = newStart
        selEnd = newEnd
        val ours = editor.matchesOwnEdits(newStart, newEnd) ?: (host.now() - lastOwnEditAt < OWN_EDIT_WINDOW_MS)
        if (ours) return true
        if (composing.isNotEmpty() && candidatesStart >= 0 && newStart == candidatesEnd && newEnd == candidatesEnd) return true
        if (composing.isNotEmpty()) {
            editor.finishComposing()
            composing.clear()
            composingFromGesture = false
        }
        undo = null
        autoSpace = false
        spaceBeforeNext = false
        flushLearn()
        updateCaps()
        refreshSuggestions()
        return false
    }

    /** A message was captured: the counts start again for the next one in this field. */
    fun resetLog() { log = FieldLog() }

    // ---- keys ----

    fun onShift() {
        val now = host.now()
        when {
            capsLock -> { capsLock = false; shifted = false }
            shifted && now - lastShiftAt < DOUBLE_TAP_MS -> { capsLock = true }
            else -> shifted = !shifted
        }
        lastShiftAt = now
        host.shiftChanged(shifted, capsLock)
    }

    fun onCapsLock() { capsLock = true; shifted = true; host.shiftChanged(true, true) }

    /** A character key, an accent from the long-press popup, ".com", or an emoji. */
    fun onText(text: String) {
        if (text.isEmpty()) return
        touch()
        undo = null
        val single = text.codePointCount(0, text.length) == 1
        val cp = text.codePointAt(0)
        val wordChar = single && (Character.isLetterOrDigit(cp) || (composing.isNotEmpty() && (text == "'" || text == "’")))
        if (wordChar) {
            typeWordChar(text)
        } else {
            typeSeparator(text)
        }
    }

    private fun typeWordChar(text: String) {
        if (composingFromGesture) finalizeComposing(autocorrect = false)
        edit {
            if (composing.isEmpty()) {
                flushLearn()
                if (spaceBeforeNext && needsSpaceBefore()) editor.commit(" ")
                spaceBeforeNext = false
                autoSpace = false
            }
            val c = if (capsLock || shifted) text.uppercase() else text
            composing.append(c)
            editor.setComposing(composing.toString())
        }
        if (shifted && !capsLock) { shifted = false; host.shiftChanged(false, false) }
        refreshSuggestions()
    }

    private fun typeSeparator(text: String) {
        edit {
            if (composing.isNotEmpty()) commitComposing(autocorrect = true, separator = "")
            val punct = text.length == 1 && text[0] in ATTACHING_PUNCT
            if (punct && autoSpace && editor.textBefore(1)?.toString() == " ") editor.deleteBefore(1)
            editor.commit(text)
            autoSpace = false
            spaceBeforeNext = false
        }
        updateCaps()
        refreshSuggestions()
    }

    fun onSpace() {
        touch()
        val now = host.now()
        undo = null
        edit {
            if (composing.isNotEmpty()) {
                commitComposing(autocorrect = true, separator = " ")
                lastSpaceAt = now
            } else {
                val before = editor.textBefore(2)?.toString().orEmpty()
                if (host.doubleSpacePeriod && now - lastSpaceAt < DOUBLE_SPACE_MS && before.length == 2 &&
                    before[1] == ' ' && (before[0].isLetterOrDigit() || before[0] in "\"')”’")
                ) {
                    editor.deleteBefore(1)
                    editor.commit(". ")
                    lastSpaceAt = 0
                } else {
                    editor.commit(" ")
                    lastSpaceAt = now
                }
            }
            autoSpace = false
            spaceBeforeNext = false
        }
        updateCaps()
        refreshSuggestions()
    }

    fun onBackspace() {
        touch()
        lastKeyWasDelete = true
        log.backspaces++
        val u = undo
        undo = null
        edit {
            if (u != null && editor.textBefore(u.corrected.length + u.separator.length)?.toString() == u.corrected + u.separator) {
                // Undo the autocorrection: bring back what was typed, and don't correct it again here.
                editor.deleteBefore(u.corrected.length + u.separator.length)
                pendingLearn = null
                log.autocorrections.remove(u.typed to u.corrected)
                noCorrect += u.typed
                composing.setLength(0)
                composing.append(u.typed)
                composingFromGesture = false
                editor.setComposing(u.typed)
                return@edit
            }
            val sel = editor.selectedText()
            when {
                !sel.isNullOrEmpty() -> editor.commit("")
                composingFromGesture -> {
                    // A swiped word goes in one press, with the space we put before it.
                    // Read before writing: apps apply a batch's edits only when it ends.
                    val spaceBefore = autoSpaceBeforeGesture &&
                        editor.textBefore(composing.length + 1)?.firstOrNull() == ' '
                    composing.clear(); composingFromGesture = false
                    editor.setComposing(""); editor.finishComposing()
                    if (spaceBefore) editor.deleteBefore(1)
                    spaceBeforeNext = false
                    autoSpaceBeforeGesture = false
                }
                composing.isNotEmpty() -> {
                    val cut = lastGraphemeStart(composing)
                    composing.setLength(cut)
                    if (composing.isEmpty()) { editor.setComposing(""); editor.finishComposing() } else editor.setComposing(composing.toString())
                }
                else -> {
                    val before = editor.textBefore(16)?.toString()
                    // No text access (some apps): delete one char and let the app handle it.
                    if (before == null) editor.deleteBefore(1)
                    else if (before.isNotEmpty()) editor.deleteBefore(before.length - lastGraphemeStart(before))
                    autoSpace = false
                }
            }
        }
        updateCaps()
        refreshSuggestions()
    }

    /** Swipe left from backspace: highlight [words] whole words before the cursor. */
    fun onSelectWords(words: Int) {
        if (composing.isNotEmpty()) finalizeComposing(autocorrect = false)
        if (selStart < 0) return
        if (selectWordsAnchor < 0) selectWordsAnchor = selStart
        val before = editor.textBefore(400)?.toString() ?: return
        var i = before.length
        repeat(words) {
            while (i > 0 && !before[i - 1].isLetterOrDigit()) i--
            while (i > 0 && (before[i - 1].isLetterOrDigit() || before[i - 1] in "'’-")) i--
        }
        val start = selectWordsAnchor - (before.length - i)
        edit { editor.setSelection(start, selectWordsAnchor) }
    }

    fun onSelectWordsDone(words: Int) {
        if (words > 0) lastKeyWasDelete = true
        if (selectWordsAnchor >= 0) {
            edit {
                if (words > 0) editor.commit("") else editor.setSelection(selectWordsAnchor, selectWordsAnchor)
            }
        }
        selectWordsAnchor = -1
        updateCaps()
        refreshSuggestions()
    }

    fun onCursorDrag(steps: Int) {
        if (composing.isNotEmpty()) finalizeComposing(autocorrect = false)
        undo = null
        if (selStart < 0) { repeat(kotlin.math.abs(steps)) { editor.sendArrow(steps > 0) }; return }
        val target = (selStart + steps).coerceAtLeast(0)
        edit { editor.setSelection(target, target) }
        selStart = target; selEnd = target
    }

    fun onAction() {
        touch()
        undo = null
        if (field.action == ImeAction.ENTER) {
            edit {
                if (composing.isNotEmpty()) commitComposing(autocorrect = true, separator = "")
                editor.commit("\n")
            }
            updateCaps()
            refreshSuggestions()
            return
        }
        if (composing.isNotEmpty()) finalizeComposing(autocorrect = false)
        flushLearn()
        recordOpening()
        val id = field.actionId
        if (id == FieldInfo.IME_ACTION_UNSPECIFIED || id == FieldInfo.IME_ACTION_NONE || field.action == ImeAction.ENTER) editor.sendEnter()
        else editor.performEditorAction(id)
    }

    fun onSuggestion(word: String) {
        touch()
        val typedLiteral = composing.isNotEmpty() && word == composing.toString()
        edit {
            if (composing.isNotEmpty()) {
                val ctx = context(composing.length)
                if (typedLiteral) noCorrect += word
                editor.setComposing(word)
                editor.finishComposing()
                composing.clear()
                composingFromGesture = false
                queueLearn(word, ctx)
            } else {
                flushLearn()
                if (needsSpaceBefore()) editor.commit(" ")
                val ctx = context(0)
                editor.commit(word)
                learnWords(word, ctx)
            }
            editor.commit(" ")
            autoSpace = true
            spaceBeforeNext = false
        }
        undo = null
        updateCaps()
        refreshSuggestions()
    }

    fun onForget(word: String) {
        host.predictor?.history?.forget(word)
        refreshSuggestions()
    }

    // ---- swipe ----

    private var autoSpaceBeforeGesture = false

    fun onGesture(points: List<GestureDecoder.Point>, geo: GestureDecoder.Geometry) {
        val decoder = host.gestures ?: return
        val predictor = host.predictor ?: return
        touch()
        undo = null
        if (composing.isNotEmpty()) {
            edit {
                if (composingFromGesture) { editor.finishComposing(); queueLearn(composing.toString(), context(composing.length)); composing.clear() }
                else commitComposing(autocorrect = true, separator = "")
            }
            composingFromGesture = false
            spaceBeforeNext = true
        }
        val (p1, p2) = context(0)
        val upper = capsLock
        val cap = shifted || capsLock
        val seq = ++gestureSeq
        val extra = predictor.history.personalWords(null).map { it.spelling }
        host.background {
            val found = decoder.decode(points, geo, { predictor.lm(it, p1, p2) }, extra)
            host.main {
                if (seq != gestureSeq || found.isEmpty()) return@main
                val words = found.map { cased(it.word, cap, upper) }
                edit {
                    flushLearn()
                    autoSpaceBeforeGesture = needsSpaceBefore()
                    if (autoSpaceBeforeGesture) editor.commit(" ")
                    composing.clear(); composing.append(words[0])
                    composingFromGesture = true
                    editor.setComposing(words[0])
                }
                log.swipedWords++
                if (shifted && !capsLock) { shifted = false; host.shiftChanged(false, false) }
                spaceBeforeNext = true
                val slots = listOf(words.getOrElse(1) { "" }, words[0], words.getOrElse(2) { "" })
                lastSuggestions = Suggestions(words[0], found.map { Candidate(it.word, it.score, Candidate.Kind.GESTURE) }, null)
                host.showSuggestions(slots, true, emptySet())
            }
        }
    }

    // ---- internals ----

    /** Commit the composing word, autocorrected if asked, then [separator]. */
    private fun commitComposing(autocorrect: Boolean, separator: String) {
        val typed = composing.toString()
        val ctx = context(typed.length)
        var final = typed
        if (autocorrect && !composingFromGesture && field.wantsAutoCorrect && host.autocorrect != AutocorrectStrength.OFF) {
            final = if (lastSuggestions.typed == typed) lastSuggestions.autoCorrection?.word ?: typed
            else {
                // Typing outran the background suggestions: decide on the spot (cheap for known words).
                val t0 = System.nanoTime()
                (host.predictor?.autoCorrection(typed, ctx.first, ctx.second, host.autocorrect, noCorrect)?.word ?: typed)
                    .also { host.trace("space decision '$typed'", (System.nanoTime() - t0) / 1_000_000) }
            }
        }
        if (typed in noCorrect) final = typed
        if (!composingFromGesture) log.tappedWords++
        editor.setComposing(final)
        editor.finishComposing()
        composing.clear()
        composingFromGesture = false
        if (separator.isNotEmpty()) editor.commit(separator)
        queueLearn(final, ctx)
        if (final != typed) {
            log.autocorrections += typed to final
            undo = Undo(typed, final, separator)
        }
    }

    private fun finalizeComposing(autocorrect: Boolean) {
        edit { commitComposing(autocorrect, "") }
    }

    /** A tapped opener may be a phrase: learn its words in order, the last one after the usual wait. */
    private fun learnWords(text: String, ctx: Pair<String?, String?>) {
        val words = WORD.findAll(text).map { it.value }.toList()
        if (words.size <= 1) { queueLearn(text.trim(), ctx); return }
        var p1 = ctx.first; var p2 = ctx.second
        for ((i, w) in words.withIndex()) {
            queueLearn(w, p1 to p2)
            if (i < words.size - 1) flushLearn()
            p2 = p1; p1 = w
        }
    }

    /** Save the field's opening, if one was typed since it was last empty. */
    private fun recordOpening() {
        val t = openingText
        openingText = null
        openingArmed = false
        if (t.isNullOrBlank() || !field.mayOpen) return
        host.openers?.record(field.packageName, t)
    }

    private fun queueLearn(word: String, ctx: Pair<String?, String?>): Learn? {
        flushLearn()
        if (!mayLearn() || word.isBlank() || word.none { it.isLetter() }) return null
        return Learn(word, ctx.first, ctx.second).also { pendingLearn = it }
    }

    /** Learning waits one word, so an undone autocorrection never teaches the wrong word. */
    private fun flushLearn() {
        val l = pendingLearn ?: return
        pendingLearn = null
        if (!mayLearn()) return
        host.predictor?.history?.learn(l.word, l.prev1, l.prev2)
    }

    private fun mayLearn() = field.mayLearn && !host.incognito

    /** Two previous words, ignoring the last [skip] chars (the composing word). Sentence start → <s>. */
    private fun context(skip: Int): Pair<String?, String?> = parseContext(editor.textBefore(120 + skip)?.toString(), skip)

    private fun parseContext(before: String?, skip: Int): Pair<String?, String?> {
        val t = before?.let { it.substring(0, (it.length - skip).coerceAtLeast(0)) } ?: return S to null
        val words = WORD.findAll(t).toList()
        fun boundary(from: Int, to: Int) = t.substring(from, to).any { it in ".!?\n" }
        val last = words.lastOrNull() ?: return S to null
        if (boundary(last.range.last + 1, t.length)) return S to null
        val prev = words.getOrNull(words.size - 2)
        val p2 = if (prev == null || boundary(prev.range.last + 1, last.range.first)) S else prev.value
        return last.value to p2
    }

    private fun refreshSuggestions() {
        val predictor = host.predictor
        val typed = composing.toString()
        // Only cheap reads on the main thread; the word parsing happens in the background.
        val before = editor.textBefore(120 + typed.length)?.toString()
        val empty = typed.isEmpty() && before != null && before.isEmpty() && editor.textAfter(1).isNullOrEmpty()
        if (empty) {
            // Emptied by the app (sent) rather than by deleting: what was there was an opening.
            if (!lastKeyWasDelete) recordOpening()
            openingText = null
            openingArmed = true
        } else if (openingArmed && before != null && before.length < 120 + typed.length) {
            openingText = before
        }
        val openers = host.openers?.takeIf { empty && field.mayOpen && host.openerMode != OpenerMode.OFF }
        val wants = predictor != null && field.wantsSuggestions
        if (!wants && openers == null) {
            lastSuggestions = Suggestions.EMPTY
            host.showSuggestions(emptyList(), composing.isNotEmpty(), emptySet())
            return
        }
        val seq = ++suggestSeq
        val strength = if (field.wantsAutoCorrect) host.autocorrect else AutocorrectStrength.OFF
        val skip = HashSet(noCorrect)
        val app = field.packageName
        val mode = host.openerMode
        host.background {
            val opening = openers?.suggest(app, mode).orEmpty()
            if (opening.isNotEmpty() || !wants) {
                // Only your own openers: generic sentence starters are noise in a search box.
                val w = opening
                host.main {
                    if (seq != suggestSeq) return@main
                    lastSuggestions = Suggestions.EMPTY
                    if (w.isEmpty()) host.showSuggestions(emptyList(), false, emptySet())
                    else host.showOpeners(listOf(w.getOrElse(1) { "" }, w[0], w.getOrElse(2) { "" }))
                }
                return@background
            }
            val p = predictor!!
            val (p1, p2) = parseContext(before, typed.length)
            val s = p.suggest(typed, p1, p2, strength, skip)
            val forgettable = s.candidates.filter { p.history.count(it.word) > 0 && !p.dict.contains(it.word) }
                .map { it.word.lowercase() }.toSet()
            host.main {
                if (seq != suggestSeq) return@main
                lastSuggestions = s
                val slots = if (typed.isEmpty()) {
                    val w = s.candidates.map { cased(it.word, shifted, capsLock) }
                    listOf(w.getOrElse(1) { "" }, w.getOrElse(0) { "" }, w.getOrElse(2) { "" })
                } else s.strip()
                host.showSuggestions(slots, typed.isNotEmpty(), forgettable)
            }
        }
    }

    private fun updateCaps() {
        if (capsLock) return
        val want = host.autoCapitalize && field.wantsCaps && composing.isEmpty() && editor.capsMode() != 0
        if (want != shifted) { shifted = want; host.shiftChanged(shifted, false) }
    }

    private fun needsSpaceBefore(): Boolean {
        val c = editor.textBefore(1)?.toString()?.lastOrNull() ?: return false
        return c.isLetterOrDigit() || c in ".,!?;:)\"'’”"
    }

    private fun touch() {
        lastKeyWasDelete = false
        val now = host.now()
        if (log.firstKeyAt == 0L) log.firstKeyAt = now
        log.lastKeyAt = now
    }

    private inline fun edit(block: () -> Unit) {
        editor.beginBatch()
        try { block() } finally { editor.endBatch(); lastOwnEditAt = host.now() }
    }

    private fun cased(w: String, cap: Boolean, upper: Boolean) = when {
        upper -> w.uppercase()
        cap -> w.replaceFirstChar { it.uppercaseChar() }
        else -> w
    }

    private fun lastGraphemeStart(s: CharSequence): Int {
        if (s.isEmpty()) return 0
        val it = BreakIterator.getCharacterInstance()
        it.setText(s.toString())
        val b = it.preceding(s.length)
        return if (b == BreakIterator.DONE) 0 else b
    }

    companion object {
        const val DOUBLE_TAP_MS = 350L
        const val DOUBLE_SPACE_MS = 1_200L
        const val OWN_EDIT_WINDOW_MS = 300L
        private const val S = UserHistory.SENTENCE_START
        private const val ATTACHING_PUNCT = ".,!?;:)…"
        private val WORD = Regex("[\\p{L}\\p{N}][\\p{L}\\p{N}'’-]*")
        fun isWordChar(c: Char) = c.isLetterOrDigit() || c == '\'' || c == '’'
    }
}
