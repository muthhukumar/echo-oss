package com.muthukumar.echo.ime

import com.muthukumar.echo.engine.AutocorrectStrength
import com.muthukumar.echo.engine.Dictionary
import com.muthukumar.echo.engine.FieldInfo
import com.muthukumar.echo.engine.GestureDecoder
import com.muthukumar.echo.engine.Layouts
import com.muthukumar.echo.engine.OpenerMode
import com.muthukumar.echo.engine.Openers
import com.muthukumar.echo.engine.Predictor
import com.muthukumar.echo.engine.UserHistory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class InputControllerTest {
    companion object {
        val dict: Dictionary by lazy { File("src/main/assets/dict/en_main.ecd").inputStream().use { Dictionary.load(it) } }
        val decoder: GestureDecoder by lazy { GestureDecoder(dict) }
    }

    private var clock = 1_800_000_000_000L
    private val history = UserHistory { clock }
    private val ed = FakeEditor()
    private var strip: List<String> = emptyList()
    private var openerStrip: List<String>? = null
    private val openerLog = Openers({ clock }) { 21 * 60 }
    private val host = object : InputController.Host {
        override val openers = openerLog
        override var openerMode = OpenerMode.WORD
        override fun showOpeners(slots: List<String>) { strip = slots; openerStrip = slots }
        override val predictor = Predictor(dict, history)
        override val gestures = decoder
        override var autocorrect = AutocorrectStrength.MODEST
        override val autoCapitalize = true
        override val doubleSpacePeriod = true
        override var incognito = false
        override fun now() = clock
        override fun background(job: () -> Unit) = job()
        override fun main(job: () -> Unit) = job()
        override fun showSuggestions(slots: List<String>, typing: Boolean, forgettable: Set<String>) { strip = slots; openerStrip = null }
        override fun shiftChanged(shifted: Boolean, locked: Boolean) {}
    }
    private val c = InputController(ed, host)
    private val text = FieldInfo(FieldInfo.TYPE_CLASS_TEXT or FieldInfo.TYPE_TEXT_FLAG_CAP_SENTENCES)

    private fun type(s: String) {
        for (ch in s) {
            clock += 120
            when (ch) {
                ' ' -> c.onSpace()
                else -> c.onText(ch.lowercaseChar().toString().let { if (ch.isUpperCase()) { c.onShift(); it } else it })
            }
        }
    }

    private fun startIn(field: FieldInfo = text) { c.start(field, 0, 0) }

    @Test fun `auto-caps at the start and after a full stop`() {
        startIn()
        type("hi there. ok ")
        assertEquals("Hi there. Ok ", ed.toString())
    }

    @Test fun `typos are corrected on space and the correction is logged`() {
        startIn()
        type("i want to recieve ")
        assertEquals("I want to receive ", ed.toString())
        assertTrue(c.log.autocorrections.contains("recieve" to "receive"))
    }

    @Test fun `backspace right after an autocorrection undoes it, and it is not redone`() {
        startIn()
        type("ok recieve ")
        assertEquals("Ok receive ", ed.toString())
        c.onBackspace()
        assertEquals("Ok recieve", ed.toString())
        assertEquals("recieve", ed.composing)
        type(" ")
        assertEquals("Ok recieve ", ed.toString())
        assertTrue(c.log.autocorrections.none { it.first == "recieve" })
    }

    @Test fun `double space types a full stop and capitalises`() {
        startIn()
        type("see you  then")
        assertEquals("See you. Then", ed.toString())
    }

    @Test fun `picking a suggestion adds a space that punctuation removes`() {
        startIn()
        type("hel")
        c.onSuggestion("hello")
        assertEquals("Hello ", ed.toString().replaceFirstChar { it.uppercaseChar() })
        c.onText(".")
        assertTrue(ed.toString(), ed.toString().endsWith("hello.") || ed.toString().endsWith("Hello."))
    }

    @Test fun `backspace right after a swiped word deletes the whole word`() {
        startIn()
        type("I ")
        val geo = geometry()
        c.onGesture(path("tomorrow", geo), geo)
        assertEquals("I tomorrow", ed.toString())
        c.onBackspace()
        assertEquals("I ", ed.toString())
        c.onGesture(path("see", geo), geo)
        c.onGesture(path("you", geo), geo)
        assertEquals("I see you", ed.toString())
        c.onBackspace()
        assertEquals("the space added before a swiped word goes with it", "I see", ed.toString())
    }

    @Test fun `swiped words get spaces between them`() {
        startIn()
        val geo = geometry()
        c.onGesture(path("see", geo), geo)
        c.onGesture(path("you", geo), geo)
        assertEquals("See you", ed.toString())
    }

    @Test fun `password fields are never learned`() {
        for (t in listOf(FieldInfo.TYPE_TEXT_VARIATION_PASSWORD, FieldInfo.TYPE_TEXT_VARIATION_WEB_PASSWORD, FieldInfo.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)) {
            startIn(FieldInfo(FieldInfo.TYPE_CLASS_TEXT or t))
            type("hunter secretword machan ")
            c.onAction()
            c.finish()
        }
        startIn(FieldInfo(FieldInfo.TYPE_CLASS_NUMBER or FieldInfo.TYPE_NUMBER_VARIATION_PASSWORD))
        type("1234 ")
        c.finish()
        assertEquals(0, history.wordCount)
        assertEquals(0, history.count("secretword"))
    }

    @Test fun `fields that opt out, and incognito, are never learned`() {
        startIn(FieldInfo(FieldInfo.TYPE_CLASS_TEXT, FieldInfo.IME_FLAG_NO_PERSONALIZED_LEARNING))
        type("machan illa ")
        c.finish()
        host.incognito = true
        startIn()
        type("machan illa ")
        c.finish()
        assertEquals(0, history.wordCount)
    }

    @Test fun `a new word shows up in suggestions after two uses`() {
        startIn()
        host.autocorrect = AutocorrectStrength.OFF
        type("ok machan ")
        type("mach")
        assertTrue(strip.toString(), "machan" !in strip.map { it.lowercase() })
        type("an ")
        type("mach")
        assertTrue(strip.toString(), "machan" in strip.map { it.lowercase() })
    }

    @Test fun `password fields get no suggestions`() {
        startIn(FieldInfo(FieldInfo.TYPE_CLASS_TEXT or FieldInfo.TYPE_TEXT_VARIATION_PASSWORD))
        type("recieve ")
        assertEquals("recieve ", ed.toString())
        assertTrue(strip.isEmpty())
    }

    @Test fun `action key sends the field action`() {
        startIn(FieldInfo(FieldInfo.TYPE_CLASS_TEXT, FieldInfo.IME_ACTION_SEND))
        type("hi")
        c.onAction()
        assertEquals(listOf(FieldInfo.IME_ACTION_SEND), ed.actions)
        assertNull(ed.composing)
    }

    // ---- openers ----

    private val launcherSearch = FieldInfo(
        FieldInfo.TYPE_CLASS_TEXT or FieldInfo.TYPE_TEXT_FLAG_NO_SUGGESTIONS, FieldInfo.IME_ACTION_SEARCH, "com.launcher",
    )

    private fun appClearsField() {
        ed.text.clear(); ed.selA = 0; ed.selB = 0
        clock += 500
        c.onSelectionUpdate(0, 0, -1, -1)
    }

    @Test fun `what is searched in the launcher comes back as an opener there, even with suggestions off`() {
        startIn(launcherSearch)
        assertNull(openerStrip)
        type("youtube")
        c.onAction()
        assertEquals(listOf("youtube"), openerLog.suggest("com.launcher", OpenerMode.WORD))
        ed.text.clear(); ed.selA = 0; ed.selB = 0
        startIn(launcherSearch)
        assertEquals(listOf("", "youtube", ""), openerStrip)
        c.onSuggestion("youtube")
        assertEquals("youtube ", ed.toString())
    }

    @Test fun `a message cleared by the app after send is recorded, one deleted by hand is not`() {
        val chat = FieldInfo(FieldInfo.TYPE_CLASS_TEXT or FieldInfo.TYPE_TEXT_FLAG_CAP_SENTENCES, 0, "com.whatsapp")
        startIn(chat)
        type("good morning. see you")
        appClearsField()
        assertEquals(listOf("Good morning"), openerLog.suggest("com.whatsapp", OpenerMode.PHRASE).take(1))
        type("oops")
        repeat(5) { clock += 100; c.onBackspace() }
        assertEquals("", ed.toString())
        c.finish()
        assertEquals(1, openerLog.size)
    }

    @Test fun `openers fill the strip in an empty field and give way once typing starts`() {
        val chat = FieldInfo(FieldInfo.TYPE_CLASS_TEXT, 0, "com.whatsapp")
        openerLog.record("com.whatsapp", "Good morning all")
        host.openerMode = OpenerMode.PHRASE
        startIn(chat)
        assertEquals("Good morning all", openerStrip?.get(1))
        c.onSuggestion("Good morning all")
        assertEquals("Good morning all ", ed.toString())
        assertNull(openerStrip)
        host.openerMode = OpenerMode.OFF
        ed.text.clear(); ed.selA = 0; ed.selB = 0
        startIn(chat)
        assertNull(openerStrip)
    }

    @Test fun `password fields never record openers`() {
        startIn(FieldInfo(FieldInfo.TYPE_CLASS_TEXT or FieldInfo.TYPE_TEXT_VARIATION_PASSWORD, FieldInfo.IME_ACTION_DONE, "com.bank"))
        type("hunter2")
        c.onAction()
        assertEquals(0, openerLog.size)
    }

    private fun geometry(): GestureDecoder.Geometry {
        val kw = 100f
        return GestureDecoder.Geometry(Layouts.qwerty().keys.filter { it.isLetter }.associate { it.text[0] to GestureDecoder.Point(it.cx * kw, it.cy * 145f) }, kw)
    }

    private fun path(word: String, geo: GestureDecoder.Geometry): List<GestureDecoder.Point> {
        val anchors = word.map { geo.centers.getValue(it) }
        val out = ArrayList<GestureDecoder.Point>()
        for (i in 0 until anchors.size - 1) for (s in 0 until 8) {
            val t = s / 8f
            out += GestureDecoder.Point(anchors[i].x + (anchors[i + 1].x - anchors[i].x) * t, anchors[i].y + (anchors[i + 1].y - anchors[i].y) * t)
        }
        out += anchors.last()
        return out
    }
}
