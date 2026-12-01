package com.muthukumar.echo.learn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class ReviewQueueTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(day: String, hour: Int) = LocalDate.parse(day).atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
    private fun card(id: String, due: Long, reps: Int = 0, created: Long = due) =
        Card(id, CardType.SENTENCE, "e-$id", "front", "back", emptyList(), Srs(due = due, reps = reps, stability = if (reps > 0) 3.0 else 0.0, lastReviewedAt = if (reps > 0) due - 3 * Fsrs.DAY_MS else null), created)

    @Test fun dueOnTheCalendarDayNotTheMinute() {
        val now = at("2026-11-27", 7)
        assertTrue(ReviewQueue.isDue(card("a", at("2026-11-27", 21)), now, zone))
        assertFalse(ReviewQueue.isDue(card("b", at("2026-11-28", 0)), now, zone))
    }

    @Test fun seenCardsFirstThenNewUpToTheDailyLimit() {
        val now = at("2026-11-27", 9)
        val cards = (1..15).map { card("n$it", at("2026-11-26", 0) + it, created = at("2026-11-26", 0) + it) } +
            listOf(card("r2", at("2026-11-25", 9), reps = 2), card("r1", at("2026-11-20", 9), reps = 1), card("later", at("2026-12-01", 9), reps = 1))
        val q = ReviewQueue.build(cards, now, zone, newLimit = 10, newStartedToday = 3)
        assertEquals(listOf("r1", "r2") + (1..7).map { "n$it" }, q.map { it.id })
    }

    @Test fun newStartedTodayCountsDistinctNewCardsSinceMidnight() {
        val now = at("2026-11-27", 20)
        val reviews = listOf(
            Review("a", Rating.MISSED, at("2026-11-27", 8), wasNew = true),
            Review("a", Rating.GOT_IT, at("2026-11-27", 9), wasNew = false),
            Review("b", Rating.GOT_IT, at("2026-11-27", 10), wasNew = true),
            Review("c", Rating.GOT_IT, at("2026-11-26", 23), wasNew = true),
        )
        assertEquals(2, ReviewQueue.newStartedToday(reviews, now, zone))
    }

    /** Phase 4 acceptance: a corrected entry's card appears on its due date, and my rating moves it. */
    @Test fun ratingMovesTheCardToItsNextDueDate() {
        val fsrs = Fsrs()
        val created = at("2026-11-27", 2)
        var c = card("s", created, created = created)
        val morning = at("2026-11-27", 8)
        assertEquals(listOf("s"), ReviewQueue.build(listOf(c), morning, zone, 10, 0).map { it.id })
        c = c.copy(srs = fsrs.review(c.srs, Rating.GOT_IT, morning))
        assertTrue(ReviewQueue.build(listOf(c), morning, zone, 10, 1).isEmpty())
        val dueDay = Insights.day(c.srs.due, zone)
        assertEquals(LocalDate.parse("2026-11-29"), dueDay) // Got it on a new card: 2 days
        assertTrue(ReviewQueue.build(listOf(c), at("2026-11-28", 22), zone, 10, 0).isEmpty())
        assertEquals(1, ReviewQueue.build(listOf(c), at("2026-11-29", 6), zone, 10, 0).size)
        val missed = c.copy(srs = fsrs.review(c.srs, Rating.MISSED, at("2026-11-29", 6)))
        assertEquals(LocalDate.parse("2026-11-30"), Insights.day(missed.srs.due, zone))
    }
}
