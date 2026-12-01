package com.muthukumar.echo.learn

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Which cards to review today. A card is due on its calendar day (local time), not to the minute,
 * so a card due "tomorrow" shows up first thing in the morning. Cards already seen come first,
 * oldest due first; then new cards, oldest first, up to the daily new-card limit minus the new
 * cards already started today.
 */
object ReviewQueue {
    fun startOfDay(day: LocalDate, zone: ZoneId): Long = day.atStartOfDay(zone).toInstant().toEpochMilli()
    fun today(now: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()

    fun isDue(card: Card, now: Long, zone: ZoneId): Boolean =
        card.srs.due < startOfDay(today(now, zone).plusDays(1), zone)

    /** Drill cards are not in Review; they are practised on the Practice screen ([practice]). */
    fun build(cards: List<Card>, now: Long, zone: ZoneId, newLimit: Int, newStartedToday: Int): List<Card> {
        val due = cards.filter { it.type != CardType.DRILL && isDue(it, now, zone) }
        val seen = due.filter { !it.srs.isNew }.sortedWith(compareBy({ it.srs.due }, { it.createdAt }))
        val fresh = due.filter { it.srs.isNew }.sortedWith(compareBy({ it.createdAt }, { it.id }))
            .take((newLimit - newStartedToday).coerceAtLeast(0))
        return seen + fresh
    }

    /**
     * Drills due today: seen ones first (oldest due first), then new ones in the order they were
     * written. No new-card limit: a week's set is about nine drills.
     */
    fun practice(cards: List<Card>, now: Long, zone: ZoneId): List<Card> {
        val due = cards.filter { it.type == CardType.DRILL && isDue(it, now, zone) }
        return due.filter { !it.srs.isNew }.sortedWith(compareBy({ it.srs.due }, { it.createdAt })) +
            due.filter { it.srs.isNew }.sortedWith(compareBy({ it.createdAt }, { it.id }))
    }

    /** New cards first reviewed today, from the review log. */
    fun newStartedToday(reviews: List<Review>, now: Long, zone: ZoneId): Int {
        val start = startOfDay(today(now, zone), zone)
        return reviews.filter { it.wasNew && it.reviewedAt >= start }.map { it.cardId }.distinct().size
    }
}
