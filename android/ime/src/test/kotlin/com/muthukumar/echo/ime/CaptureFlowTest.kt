package com.muthukumar.echo.ime

import com.muthukumar.echo.capture.AppPolicy
import com.muthukumar.echo.capture.CaptureTracker
import com.muthukumar.echo.capture.CaptureTracker.Trigger
import com.muthukumar.echo.capture.PrivacyRules
import com.muthukumar.echo.engine.AutocorrectStrength
import com.muthukumar.echo.engine.FieldInfo
import com.muthukumar.echo.engine.FieldInfo.Companion.IME_ACTION_SEND
import com.muthukumar.echo.engine.FieldInfo.Companion.IME_ACTION_UNSPECIFIED
import com.muthukumar.echo.engine.FieldInfo.Companion.IME_FLAG_NO_ENTER_ACTION
import com.muthukumar.echo.engine.FieldInfo.Companion.TYPE_CLASS_NUMBER
import com.muthukumar.echo.engine.FieldInfo.Companion.TYPE_CLASS_TEXT
import com.muthukumar.echo.engine.FieldInfo.Companion.TYPE_TEXT_FLAG_MULTI_LINE
import com.muthukumar.echo.engine.FieldInfo.Companion.TYPE_TEXT_VARIATION_PASSWORD
import com.muthukumar.echo.engine.FieldInfo.Companion.TYPE_TEXT_VARIATION_WEB_PASSWORD
import com.muthukumar.echo.engine.Predictor
import com.muthukumar.echo.engine.UserHistory
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The keyboard's capture path end to end, against a fake app field: the real input controller,
 * the keyboard's text cache, the capture session and the tracker, wired like EchoImeService.
 */
class CaptureFlowTest {
    private var clock = 1_000_000L
    private val app = FakeInputConnection()
    private val captures = ArrayList<CaptureTracker.Capture>()
    private val timers = ArrayList<Pair<Long, Runnable>>()
    private val timer = object : CaptureSession.Timer {
        override fun post(r: Runnable, delayMs: Long) { timers += clock + delayMs to r }
        override fun cancel(r: Runnable) { timers.removeAll { it.second === r } }
    }
    private val editor = CachedEditor({ app.connection }, { field.inputType }, {})
    private val host = object : InputController.Host {
        override val predictor = Predictor(InputControllerTest.dict, UserHistory { clock })
        override val gestures = null
        override val autocorrect = AutocorrectStrength.MODEST
        override val autoCapitalize = false
        override val doubleSpacePeriod = true
        override val incognito = false
        override fun now() = clock
        override fun background(job: () -> Unit) = job()
        override fun main(job: () -> Unit) = job()
        override fun showSuggestions(slots: List<String>, typing: Boolean, forgettable: Set<String>) {}
        override fun shiftChanged(shifted: Boolean, locked: Boolean) {}
    }
    private val controller = InputController(editor, host)
    private val session = CaptureSession({ app.connection }, { editor.snapshot() }, timer, { clock }) { captures += it }
    private val policy = AppPolicy(ownPackages = setOf("com.muthukumar.echo"))
    private var field = FieldInfo(TYPE_CLASS_TEXT)

    init {
        app.onSelectionUpdate = { s, e, cs, ce -> session.onSelectionUpdate(s, e) { controller.onSelectionUpdate(s, e, cs, ce) } }
    }

    // ---- what the service does ----

    private fun focus(inputType: Int, imeOptions: Int, pkg: String) {
        field = FieldInfo(inputType, imeOptions, pkg)
        editor.reset(app.selStart, app.selEnd)
        controller.start(field, app.selStart, app.selEnd)
        session.start(pkg, PrivacyRules.mayCapture(field, policy, captureOn = true, incognito = false), restarting = false)
    }

    private fun blur() { session.finish(); controller.finish() }

    private fun type(s: String) {
        for (ch in s) {
            clock += 150
            if (ch == ' ') controller.onSpace() else controller.onText(ch.toString())
            session.onTyped()
            app.flush()
            runTimers()
        }
    }

    private fun backspace(times: Int) = repeat(times) {
        clock += 100
        session.onDeleted(); controller.onBackspace()
        app.flush(); runTimers()
    }

    private fun actionKey() {
        session.onActionKey(field.action)
        controller.onAction()
        app.flush()
    }

    /** Let [ms] pass, running each timer at its due time. */
    private fun idle(ms: Long) {
        val end = clock + ms
        while (true) {
            val next = timers.filter { it.first <= end }.minByOrNull { it.first } ?: break
            clock = maxOf(clock, next.first)
            timers.remove(next)
            next.second.run()
        }
        clock = end
    }

    private fun runTimers() {
        val due = timers.filter { it.first <= clock }
        timers.removeAll(due)
        due.forEach { it.second.run() }
    }

    // ---- chat fields ----

    private val chat = TYPE_CLASS_TEXT or TYPE_TEXT_FLAG_MULTI_LINE

    @Test fun whatsappSendButtonClearsTheFieldAndTheMessageIsCapturedOnce() {
        focus(chat, IME_ACTION_SEND or IME_FLAG_NO_ENTER_ACTION, "com.whatsapp")
        type("are you coming home tonight")
        // Tapped WhatsApp's own send button right away: the last word is still being composed.
        app.appSetText(""); app.flush()
        idle(1_000)
        blur()
        assertEquals(listOf(CaptureTracker.Capture("are you coming home tonight", "com.whatsapp", Trigger.CLEARED)), captures)
    }

    @Test fun slackSendKeyIsCapturedOnceEvenThoughTheAppClearsTheField() {
        app.onEditorAction = { app.appSetText("") }
        focus(TYPE_CLASS_TEXT, IME_ACTION_SEND, "com.Slack")
        type("I will join the call in five minutes")
        actionKey()
        idle(2_000)
        blur()
        assertEquals(1, captures.size)
        assertEquals(Trigger.ACTION, captures[0].trigger)
        assertEquals("I will join the call in five minutes", captures[0].text)
        assertEquals(listOf(IME_ACTION_SEND), app.editorActions)
    }

    @Test fun gmailBodyIsCapturedWhenFocusMovesOn() {
        focus(chat, IME_ACTION_UNSPECIFIED, "com.google.android.gm")
        type("Hi team, the build is green now. ")
        actionKey() // Enter: a new line, not a send
        type("Thanks for waiting")
        idle(1_000)
        blur()
        assertEquals(1, captures.size)
        assertEquals(Trigger.FOCUS_LOST, captures[0].trigger)
        assertEquals("Hi team, the build is green now. \nThanks for waiting", captures[0].text)
    }

    @Test fun twoMessagesInARowInTheSameChatAreBothCaptured() {
        focus(chat, IME_ACTION_SEND or IME_FLAG_NO_ENTER_ACTION, "com.whatsapp")
        type("first message for you ")
        idle(800)
        app.appSetText(""); app.flush()
        type("and here is the second one")
        idle(800)
        app.appSetText(""); app.flush()
        assertEquals(listOf("first message for you", "and here is the second one"), captures.map { it.text.trim() })
    }

    @Test fun textEditedAfterTheCursorMovedIsReadFromTheField() {
        focus(chat, IME_ACTION_SEND or IME_FLAG_NO_ENTER_ACTION, "com.whatsapp")
        type("see you at office")
        app.userMoveCursor(11); app.flush()
        type("the ")
        idle(1_000)
        app.appSetText(""); app.flush()
        assertEquals("see you at the office", captures.single().text)
    }

    // ---- never captured ----

    @Test fun deletingEverythingThenALateReadIsNotAMessage() {
        // The delayed read can run late on a busy phone; an empty field after our own deletes is ours.
        focus(chat, IME_ACTION_SEND or IME_FLAG_NO_ENTER_ACTION, "com.whatsapp")
        type("oops wrong chat")
        idle(1_000)
        backspace(20)
        clock += 3_000; runTimers()
        blur()
        assertEquals(captures.toString(), 0, captures.size)
    }

    @Test fun deletingEverythingWithBackspaceIsNotAMessage() {
        focus(chat, IME_ACTION_SEND or IME_FLAG_NO_ENTER_ACTION, "com.whatsapp")
        type("oops wrong chat")
        idle(1_000)
        backspace(20)
        idle(2_000)
        blur()
        assertEquals(captures.toString(), 0, captures.size)
    }

    @Test fun passwordFieldsAreNeverCaptured() {
        app.onEditorAction = { app.appSetText("") }
        for (v in listOf(TYPE_TEXT_VARIATION_PASSWORD, TYPE_TEXT_VARIATION_WEB_PASSWORD)) {
            focus(TYPE_CLASS_TEXT or v, IME_ACTION_SEND, "com.whatsapp")
            type("correct horse battery staple")
            idle(1_000)
            actionKey()
            blur()
        }
        focus(TYPE_CLASS_NUMBER, IME_ACTION_SEND, "com.whatsapp")
        type("123456")
        actionKey(); blur()
        assertEquals(0, captures.size)
    }

    @Test fun bankingAppsAreNeverCaptured() {
        app.onEditorAction = { app.appSetText("") }
        for (pkg in listOf("com.google.android.apps.nbu.paisa.user", "com.phonepe.app", "com.sbi.lotusintouch")) {
            focus(TYPE_CLASS_TEXT, IME_ACTION_SEND, pkg)
            type("rent for the month of december")
            idle(1_000)
            actionKey()
            blur()
        }
        assertEquals(0, captures.size)
    }

    @Test fun prefilledTextIsNotCaptured() {
        app.appSetText("a draft somebody else wrote"); app.flush()
        focus(chat, IME_ACTION_SEND, "com.whatsapp")
        idle(1_000)
        blur()
        assertEquals(0, captures.size)
    }
}
