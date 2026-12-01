package com.muthukumar.echo.learn

import com.muthukumar.echo.learn.Insights.Range
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class InsightsTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val today = LocalDate.parse("2026-11-27") // a Friday
    private fun at(day: String) = LocalDate.parse(day).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

    private val stats = listOf(
        DayStats("2026-11-23", entries = 4, words = 100, errorsByTag = mapOf("article" to 3, "spelling" to 1), reviewsDone = 5),
        DayStats("2026-11-26", entries = 2, words = 50, errorsByTag = mapOf("article" to 1, "preposition" to 2), reviewsDone = 3),
        DayStats("2026-11-27", entries = 1, words = 50, errorsByTag = mapOf("tone" to 1), reviewsDone = 2),
        DayStats("2026-11-10", entries = 5, words = 200, errorsByTag = mapOf("article" to 10, "spelling" to 6)),
        DayStats("2025-06-02", entries = 1, words = 10, errorsByTag = mapOf("tone" to 1)),
    )

    /** Phase 4 acceptance: Insights match the stats documents. */
    @Test fun weeklyNumbersAreSumsOfTheStatsDocuments() {
        val weeks = Insights.weekly(stats, today, Range.WEEKS_8)
        assertEquals(8, weeks.size)
        assertEquals(LocalDate.parse("2026-10-05"), weeks.first().start)
        val thisWeek = weeks.last()
        assertEquals(LocalDate.parse("2026-11-23"), thisWeek.start)
        assertEquals(7, thisWeek.entries)
        assertEquals(200, thisWeek.words)
        assertEquals(8, thisWeek.errors)
        assertEquals(4.0, thisWeek.per100, 1e-9)
        val nov9 = weeks.first { it.start == LocalDate.parse("2026-11-09") }
        assertEquals(8.0, nov9.per100, 1e-9)
        assertEquals(0, weeks.first().words)
        assertEquals(-0.5, Insights.trend(weeks)!!, 1e-9)
        assertEquals(stats.sumOf { it.errors } - 1, weeks.sumOf { it.errors }) // the 2025 day is outside 8 weeks
        assertEquals(stats.sumOf { it.errors }, Insights.weekly(stats, today, Range.ALL).sumOf { it.errors })
        assertEquals(LocalDate.parse("2025-06-02"), Insights.weekly(stats, today, Range.ALL).first().start)
    }

    @Test fun tagTotalsFocusAndStreak() {
        assertEquals(listOf("article" to 14, "spelling" to 7, "preposition" to 2, "tone" to 1),
            Insights.tagTotals(stats, LocalDate.parse("2026-10-05")))
        assertEquals(Insights.Focus("article", 4), Insights.focus(stats, today))
        assertEquals(2, Insights.streak(stats, today)) // 26th and 27th; the 24th and 25th have none
        assertEquals(1, Insights.streak(stats.filter { it.day != "2026-11-27" }, today)) // today not reviewed yet
        assertNull(Insights.trend(emptyList()))
    }

    private fun entry(id: String, day: String, app: String, issues: List<Issue>, ac: List<Autocorrection> = emptyList(), text: String = "the deck") =
        Entry(id, text, "android", app, app, at(day), 10, EntryStatus.CORRECTED,
            Correction("m", "n", issues.map { it.tag }.distinct(), issues, 80, null, at(day)), ac)

    @Test fun repeatedMisspelledUniqueWordsAndPerApp() {
        val about = Issue("discuss about", "discuss", "extra-word", Severity.MAJOR, "")
        val es = listOf(
            entry("1", "2026-11-26", "Slack", listOf(about, Issue("monday", "Monday", "capitalization", Severity.STYLE, "")), listOf(Autocorrection("recieve", "receive")), "I will discuss it"),
            entry("2", "2026-11-25", "Slack", listOf(about.copy(original = "Discuss about")), listOf(Autocorrection("recieve", "receive"), Autocorrection("teh", "the"))),
            entry("3", "2026-11-24", "WhatsApp", listOf(Issue("monday", "Monday", "capitalization", Severity.STYLE, "")), text = "The deck is ready"),
            entry("4", "2026-09-01", "WhatsApp", listOf(about)),
        )
        val from = LocalDate.parse("2026-11-23")
        assertEquals(listOf(Insights.Repeated("discuss about", "discuss", "extra-word", 2)), Insights.repeated(es, from, zone))
        assertEquals(listOf(Insights.Misspelled("recieve", 2), Insights.Misspelled("teh", 1)), Insights.misspelled(es, from, zone))
        assertEquals(listOf(8), Insights.uniqueWordsPerWeek(es, listOf(from), zone)) // i will discuss it the deck is ready
        val apps = Insights.perApp(es, from, zone)
        assertEquals(listOf("Slack" to 2, "WhatsApp" to 1), apps.map { it.appName to it.entries })
        assertEquals(10.0, apps.first().per100, 1e-9) // 2 errors (style doesn't count) in 20 words
    }
}

class PhraseOfTheDayTest {
    @Test fun rotatesThroughThePhrasebookThenFallsBackToARecentCorrection() {
        val ps = listOf(Phrase("a", "get back to you", null, "", 1), Phrase("b", "go over the timeline", null, "", 2))
        val d = LocalDate.ofEpochDay(10)
        assertEquals("get back to you", PhraseOfTheDay.pick(ps, emptyList(), d)!!.first)
        assertEquals("go over the timeline", PhraseOfTheDay.pick(ps, emptyList(), d.plusDays(1))!!.first)
        val c = Correction("m", "I'll get back to you.", emptyList(), emptyList(), 70, null, 0)
        val e = Entry("e", "i will revert back", "android", "slack", "Slack", 5, 4, EntryStatus.CORRECTED, c)
        assertEquals("I'll get back to you." to "Natural version · Slack", PhraseOfTheDay.pick(emptyList(), listOf(e), d))
        assertNull(PhraseOfTheDay.pick(emptyList(), listOf(e.copy(correction = c.copy(natural = "i will revert back"))), d))
    }
}
