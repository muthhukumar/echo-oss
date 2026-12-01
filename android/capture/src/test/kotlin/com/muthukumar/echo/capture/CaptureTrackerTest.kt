package com.muthukumar.echo.capture

import com.muthukumar.echo.capture.CaptureTracker.Trigger
import org.junit.Assert.assertEquals
import org.junit.Test

class CaptureTrackerTest {
    private var now = 1_000_000L
    private val out = ArrayList<CaptureTracker.Capture>()
    private val t = CaptureTracker({ now }) { out += it }

    private fun type(text: String) { t.onTyped(); t.onShadow(text); now += 100 }

    @Test fun actionKeyCapturesFieldText() {
        t.start("com.slack", allowed = true, restarting = false) { "" }
        type("see you at the standup")
        t.onAction("see you at the standup")
        assertEquals(listOf(CaptureTracker.Capture("see you at the standup", "com.slack", Trigger.ACTION)), out)
    }

    @Test fun appClearingTheFieldCapturesTheLastText() {
        t.start("com.whatsapp", true, false) { "" }
        type("are you coming home tonight")
        now += 2_000
        t.onFieldEmptied()
        assertEquals(Trigger.CLEARED, out.single().trigger)
        assertEquals("are you coming home tonight", out.single().text)
    }

    @Test fun actionThenClearCapturesOnce() {
        t.start("com.google.android.gm", true, false) { "" }
        type("thanks for the update")
        t.onAction("thanks for the update")
        now += 300
        t.onFieldEmptied()
        t.onFinish()
        assertEquals(1, out.size)
    }

    @Test fun ownDeleteEmptyingTheFieldIsNotAMessage() {
        t.start("com.whatsapp", true, false) { "" }
        type("wrong chat sorry")
        t.onOwnDelete()
        now += 200
        t.onFieldEmptied()
        t.onFinish()
        assertEquals(0, out.size)
    }

    @Test fun focusLostWithTextCaptures() {
        t.start("com.whatsapp", true, false) { "" }
        type("let me check and tell you")
        t.onFinish()
        assertEquals(Trigger.FOCUS_LOST, out.single().trigger)
    }

    @Test fun prefilledTextIsNotCaptured() {
        t.start("com.android.chrome", true, false) { "old search text" }
        t.onShadow("old search text")
        t.onAction("old search text")
        t.onFinish()
        assertEquals(0, out.size)
    }

    @Test fun restartAfterSendCapturesWhenTheFieldIsEmpty() {
        t.start("org.telegram.messenger", true, false) { "" }
        type("call me when you are free")
        now += 1_500
        t.start("org.telegram.messenger", true, restarting = true) { "" }
        assertEquals("call me when you are free", out.single().text)
    }

    @Test fun restartWithTheSameDraftKeepsGoing() {
        t.start("org.telegram.messenger", true, false) { "" }
        type("call me when")
        t.start("org.telegram.messenger", true, restarting = true) { "call me when" }
        type("call me when you are free")
        t.onAction("call me when you are free")
        assertEquals("call me when you are free", out.single().text)
    }

    @Test fun disallowedFieldNeverCaptures() {
        t.start("com.phonepe.app", allowed = false, restarting = false) { "" }
        type("paying for dinner tonight")
        t.onAction("paying for dinner tonight")
        t.onFieldEmptied()
        t.onFinish()
        assertEquals(0, out.size)
    }

    @Test fun pausingMidFieldDropsTheDraft() {
        t.start("com.whatsapp", true, false) { "" }
        type("this should not be saved")
        t.setAllowed(false)
        t.onFinish()
        assertEquals(0, out.size)
    }

    @Test fun nextMessageInTheSameFieldIsCapturedToo() {
        t.start("com.whatsapp", true, false) { "" }
        type("first message here ok")
        now += 2_000; t.onFieldEmptied()
        type("second message here ok")
        now += 2_000; t.onFieldEmptied()
        assertEquals(listOf("first message here ok", "second message here ok"), out.map { it.text })
    }
}
