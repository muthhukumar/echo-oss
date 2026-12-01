package com.muthukumar.echo.learn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class PracticeTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val now = 1_764_230_400_000L // 2025-11-27 13:30 IST
    private val day = 86_400_000L

    @Test fun `fill-in and fix answers ignore case, quotes, spacing and the full stop`() {
        assertTrue(Drills.isRight("I am going to ___ office", "the", " The "))
        assertTrue(Drills.isRight("I am going to ___ office", "the", "I am going to the office."))
        assertFalse(Drills.isRight("I am going to ___ office", "the", "a"))
        assertFalse(Drills.isRight("I am going to ___ office", "the", ""))
        assertTrue(Drills.isRight("Where you are going?", "Where are you going?", "where are  you going"))
        assertTrue(Drills.isRight("x", "I don't know.", "I don’t know"))
        assertEquals("I am going to the office" to (14 until 17), Drills.filled("I am going to ___ office", "the"))
        assertEquals("Fixed." to null, Drills.filled("Fix me.", "Fixed."))
    }

    private fun entry(id: String, at: Long, vararg ac: Pair<String, String>) =
        Entry(id, "text", "android", "app", "App", at, 3, EntryStatus.CORRECTED, autocorrections = ac.map { Autocorrection(it.first, it.second) })

    @Test fun `a word autocorrect fixed in 3 messages becomes one spelling card`() {
        val entries = listOf(
            entry("a", now, "recieve" to "receive", "teh" to "the"),
            entry("b", now - day, "recieve" to "receive", "teh" to "the"),
            entry("c", now - 2 * day, "receve" to "receive", "teh" to "the"),
            entry("d", now - 3 * day, "recieve" to "receive", "Im" to "I'm"),
            entry("e", now - 90 * day, "Im" to "I'm"), // too old
            entry("f", now, "Im" to "I'm", "monday" to "Monday", "x1" to "x2"),
            entry("g", now, "monday" to "Monday", "teh" to "the"),
            entry("h", now, "monday" to "Monday"),
        )
        val c = SpellingCards.candidates(entries, emptyList(), now)
        assertEquals(listOf(SpellingCards.Candidate("recieve", "receive", 4), SpellingCards.Candidate("teh", "the", 4)), c)
        val card = SpellingCards.card(c[0], now)
        assertEquals("spelling-recieve", card.id)
        assertEquals(CardType.SPELLING, card.type)
        // An existing card for the word (from the MCP server or an earlier run) stops a second one.
        assertEquals(listOf("teh"), SpellingCards.candidates(entries, listOf(card), now).map { it.typed })
        val mcpCard = card.copy(id = "spelling-recive", front = "recive")
        assertEquals(listOf("teh"), SpellingCards.candidates(entries, listOf(mcpCard), now).map { it.typed })
        assertEquals("spelling-don_t", SpellingCards.cardId("Don't"))
    }

    private fun card(id: String, type: CardType, due: Long, reps: Int = 0, created: Long = 0) =
        Card(id, type, null, "f", "b", emptyList(), Srs(due = due, reps = reps), created)

    @Test fun `drills are practised apart from review`() {
        val cards = listOf(
            card("s1", CardType.SENTENCE, now),
            card("d-new2", CardType.DRILL, now, created = 2),
            card("d-new1", CardType.DRILL, now, created = 1),
            card("d-seen", CardType.DRILL, now - day, reps = 1),
            card("d-later", CardType.DRILL, now + 3 * day, reps = 1),
        )
        assertEquals(listOf("s1"), ReviewQueue.build(cards, now, zone, 10, 0).map { it.id })
        assertEquals(listOf("d-seen", "d-new1", "d-new2"), ReviewQueue.practice(cards, now, zone).map { it.id })
    }

    @Test fun `report markdown`() {
        val md = """
            ## This week
            You sent **12 messages** and
            made 3 errors.

            ### Verb tense
            - **I go → I went** yesterday
            1. Try `this`
            * _soft_ emphasis
        """.trimIndent()
        val b = ReportMarkdown.parse(md)
        assertEquals(ReportMarkdown.Block.Heading(2, listOf(ReportMarkdown.Span("This week", false))), b[0])
        assertEquals(ReportMarkdown.Block.Para(listOf(
            ReportMarkdown.Span("You sent ", false), ReportMarkdown.Span("12 messages", true), ReportMarkdown.Span(" and made 3 errors.", false),
        )), b[1])
        assertEquals(ReportMarkdown.Block.Heading(3, listOf(ReportMarkdown.Span("Verb tense", false))), b[2])
        assertEquals(ReportMarkdown.Block.Bullet("•", listOf(ReportMarkdown.Span("I go → I went", true), ReportMarkdown.Span(" yesterday", false))), b[3])
        assertEquals(ReportMarkdown.Block.Bullet("1.", listOf(ReportMarkdown.Span("Try this", false))), b[4])
        assertEquals(ReportMarkdown.Block.Bullet("•", listOf(ReportMarkdown.Span("soft emphasis", false))), b[5])
        assertEquals(6, b.size)
    }
}
