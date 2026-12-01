package com.muthukumar.echo.learn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.exp

class FsrsTest {
    private val f = Fsrs()
    private val w = Fsrs.DEFAULT_PARAMETERS
    private val t0 = 1_767_258_000_000L // 2026-01-01 09:00 UTC
    private val day = Fsrs.DAY_MS

    @Test fun firstReviewUsesInitialStabilityAndDifficulty() {
        val new = Srs(due = t0)
        for (r in Rating.entries) {
            val s = f.review(new, r, t0)
            assertEquals(w[r.grade - 1], s.stability, 1e-9)
            assertEquals((w[4] - exp(w[5] * (r.grade - 1)) + 1).coerceIn(1.0, 10.0), s.difficulty, 1e-9)
            assertEquals(1, s.reps)
            assertEquals(0, s.lapses)
            assertEquals(t0, s.lastReviewedAt)
        }
    }

    @Test fun retrievabilityIsDesiredRetentionAfterStabilityDays() {
        assertEquals(0.9, f.retrievability(7.0, 7.0), 1e-9)
        assertEquals(1.0, f.retrievability(7.0, 0.0), 1e-9)
        // At 90% desired retention the interval is the stability, rounded, at least a day.
        assertEquals(7, f.interval(7.2))
        assertEquals(1, f.interval(0.212))
        assertEquals(2, f.interval(2.3065))
        assertEquals(365, f.interval(10_000.0))
    }

    @Test fun ratingsOrderIntervalsAndMissedCountsALapse() {
        var s = f.review(Srs(due = t0), Rating.GOT_IT, t0)
        s = f.review(s, Rating.GOT_IT, s.due)
        val now = s.due
        val p = f.preview(s, now)
        assertTrue(p.toString(), p.getValue(Rating.MISSED) < p.getValue(Rating.PARTLY))
        assertTrue(p.toString(), p.getValue(Rating.PARTLY) < p.getValue(Rating.GOT_IT))
        val missed = f.review(s, Rating.MISSED, now)
        assertEquals(1, missed.lapses)
        assertTrue(missed.stability < s.stability)
        assertTrue(missed.difficulty > s.difficulty)
        assertEquals(now + p.getValue(Rating.MISSED) * day, missed.due)
    }

    @Test fun gotItOnTimeKeepsGrowingTheInterval() {
        var s = Srs(due = t0)
        var now = t0
        var last = 0L
        repeat(6) {
            s = f.review(s, Rating.GOT_IT, now)
            val gap = (s.due - now) / day
            assertTrue("gap $gap after $last", gap >= last)
            last = gap
            now = s.due
        }
        assertTrue(last > 30)
    }

    @Test fun sameDayReviewUsesShortTermFormula() {
        val s = f.review(Srs(due = t0), Rating.GOT_IT, t0)
        val again = f.review(s, Rating.GOT_IT, t0 + 2 * 3_600_000L)
        val expected = s.stability * maxOf(1.0, exp(w[17] * (3 - 3 + w[18])) * Math.pow(s.stability, -w[19]))
        assertEquals(expected, again.stability, 1e-9)
    }

    @Test fun elapsedDaysFloorsLikePython() {
        assertEquals(0, Fsrs.elapsedDays(t0, t0 + day - 1))
        assertEquals(1, Fsrs.elapsedDays(t0, t0 + day))
    }
}
