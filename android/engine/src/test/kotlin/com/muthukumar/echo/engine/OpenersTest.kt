package com.muthukumar.echo.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenersTest {
    private val day = 86_400_000L
    private val hour = 3_600_000L
    /** Midnight UTC; minutes of the day are taken in UTC so the test doesn't depend on the zone. */
    private var clock = 1_800_000_000_000L / day * day
    private val o = Openers({ clock }) { at -> ((at % day) / 60_000).toInt() }

    private val launcher = "com.google.android.apps.nexuslauncher"

    private fun at(h: Int, daysAgo: Int = 0) { clock = clock / day * day - daysAgo * day + h * hour }

    @Test fun `the opening is the first sentence, at most six words`() {
        assertEquals("youtube", Openers.opening("  youtube  "))
        assertEquals("Good morning", Openers.opening("Good morning. How are you?"))
        assertEquals("one two three four five six", Openers.opening("one two three four five six seven"))
        assertEquals("hey", Openers.opening("hey,\nwhat's up"))
        assertNull(Openers.opening(" ... "))
    }

    @Test fun `evening habit wins in the evening, morning habit in the morning`() {
        for (d in 1..5) {
            at(21, d); o.record(launcher, "youtube")
            at(8, d); o.record(launcher, "gmail")
        }
        at(21); assertEquals("youtube", o.suggest(launcher, OpenerMode.WORD)[0])
        at(8); assertEquals("gmail", o.suggest(launcher, OpenerMode.WORD)[0])
    }

    @Test fun `time of day wraps around midnight`() {
        at(23, 1); o.record(launcher, "netflix")
        at(0)
        clock += 30 * 60_000 // 00:30, 90 minutes after 23:00 yesterday
        assertTrue(o.scores(launcher).getValue("netflix") > 0.3)
    }

    @Test fun `apps are kept apart`() {
        at(21, 1); o.record(launcher, "youtube"); o.record("com.whatsapp", "Hi")
        at(21)
        assertEquals(listOf("youtube"), o.suggest(launcher, OpenerMode.WORD))
        assertEquals(listOf("Hi"), o.suggest("com.whatsapp", OpenerMode.WORD))
    }

    @Test fun `one old use far from now is not enough`() {
        at(8, 60); o.record(launcher, "maps")
        at(20)
        assertEquals(emptyList<String>(), o.suggest(launcher, OpenerMode.WORD))
    }

    @Test fun `phrase mode puts repeated phrases first and fills with first words`() {
        val app = "com.whatsapp"
        for (d in 1..3) { at(8, d); o.record(app, "Good morning all") }
        at(8, 1); o.record(app, "Hello")
        at(8)
        assertEquals(listOf("Good morning all", "Good", "Hello"), o.suggest(app, OpenerMode.PHRASE))
        assertEquals(listOf("Good", "Hello"), o.suggest(app, OpenerMode.WORD))
        assertEquals(emptyList<String>(), o.suggest(app, OpenerMode.OFF))
    }

    @Test fun `new events reach the listener and old ones load without it`() {
        val seen = ArrayList<Openers.Event>()
        o.load(listOf(Openers.Event(launcher, "spotify", 21 * 60, clock - day)))
        o.listener = Openers.Listener { seen += it }
        at(21); o.record(launcher, "youtube")
        assertEquals(1, seen.size)
        assertEquals(2, o.size)
    }
}
