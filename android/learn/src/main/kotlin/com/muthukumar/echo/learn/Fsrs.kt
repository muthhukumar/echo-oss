package com.muthukumar.echo.learn

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Self-rating after comparing. FSRS grades: Missed = Again (1), Partly = Hard (2), Got it = Good (3). */
enum class Rating(val grade: Int, val label: String) {
    MISSED(1, "Missed"), PARTLY(2, "Partly"), GOT_IT(3, "Got it");
    companion object { fun of(s: String?) = entries.firstOrNull { it.name.equals(s, true) } ?: GOT_IT }
}

/**
 * FSRS-6 scheduler, ported from py-fsrs `fsrs/scheduler.py` (open-spaced-repetition, checked
 * 2026-11-27): 21 default parameters, trainable decay w[20], linear damping and mean reversion for
 * difficulty, and the same-day stability formula.
 *
 * Echo reviews once a day, so there are no minute-long learning steps: every rating schedules
 * whole days (at least one), like py-fsrs with empty learning steps and fuzzing off.
 */
class Fsrs(
    private val w: DoubleArray = DEFAULT_PARAMETERS,
    val desiredRetention: Double = 0.9,
    val maximumInterval: Int = 365,
) {
    init { require(w.size == 21) { "FSRS-6 needs 21 parameters" } }

    private val decay = -w[20]
    private val factor = 0.9.pow(1 / decay) - 1

    /** The memory state after rating `srs` at `now`. */
    fun review(srs: Srs, rating: Rating, now: Long): Srs {
        val g = rating.grade
        val stability: Double
        val difficulty: Double
        val last = srs.lastReviewedAt
        if (srs.isNew || last == null || srs.stability <= 0) {
            stability = initialStability(g)
            difficulty = clampD(initialDifficulty(g))
        } else {
            val elapsed = elapsedDays(last, now)
            stability = if (elapsed < 1) shortTermStability(srs.stability, g)
            else {
                val r = retrievability(srs.stability, elapsed.toDouble())
                clampS(if (rating == Rating.MISSED) forgetStability(srs.difficulty, srs.stability, r) else recallStability(srs.difficulty, srs.stability, r, g))
            }
            difficulty = nextDifficulty(srs.difficulty, g)
        }
        val days = interval(stability)
        return Srs(
            due = now + days * DAY_MS,
            stability = stability,
            difficulty = difficulty,
            reps = srs.reps + 1,
            lapses = srs.lapses + if (rating == Rating.MISSED && !srs.isNew) 1 else 0,
            lastReviewedAt = now,
        )
    }

    /** Days until the next review for each rating, for the labels under the rating buttons. */
    fun preview(srs: Srs, now: Long): Map<Rating, Int> =
        Rating.entries.associateWith { ((review(srs, it, now).due - now) / DAY_MS).toInt() }

    fun retrievability(stability: Double, elapsedDays: Double): Double =
        (1 + factor * max(0.0, elapsedDays) / stability).pow(decay)

    fun interval(stability: Double): Int {
        val i = (stability / factor) * (desiredRetention.pow(1 / decay) - 1)
        return min(max(i.roundToInt(), 1), maximumInterval)
    }

    private fun initialStability(g: Int) = clampS(w[g - 1])
    private fun initialDifficulty(g: Int) = w[4] - exp(w[5] * (g - 1)) + 1

    private fun nextDifficulty(d: Double, g: Int): Double {
        val delta = -(w[6] * (g - 3))
        val damped = d + (10.0 - d) * delta / 9.0
        val reverted = w[7] * initialDifficulty(4) + (1 - w[7]) * damped
        return clampD(reverted)
    }

    private fun shortTermStability(s: Double, g: Int): Double {
        var inc = exp(w[17] * (g - 3 + w[18])) * s.pow(-w[19])
        if (g >= 2) inc = max(inc, 1.0)
        return clampS(s * inc)
    }

    private fun recallStability(d: Double, s: Double, r: Double, g: Int): Double {
        val hardPenalty = if (g == 2) w[15] else 1.0
        val easyBonus = if (g == 4) w[16] else 1.0
        return s * (1 + exp(w[8]) * (11 - d) * s.pow(-w[9]) * (exp((1 - r) * w[10]) - 1) * hardPenalty * easyBonus)
    }

    private fun forgetStability(d: Double, s: Double, r: Double): Double {
        val longTerm = w[11] * d.pow(-w[12]) * ((s + 1).pow(w[13]) - 1) * exp((1 - r) * w[14])
        val shortTerm = s / exp(w[17] * w[18])
        return min(longTerm, shortTerm)
    }

    private fun clampS(s: Double) = max(s, STABILITY_MIN)
    private fun clampD(d: Double) = d.coerceIn(MIN_DIFFICULTY, MAX_DIFFICULTY)

    companion object {
        const val DAY_MS = 86_400_000L
        const val STABILITY_MIN = 0.001
        const val MIN_DIFFICULTY = 1.0
        const val MAX_DIFFICULTY = 10.0

        /** py-fsrs DEFAULT_PARAMETERS (FSRS-6). */
        val DEFAULT_PARAMETERS = doubleArrayOf(
            0.212, 1.2931, 2.3065, 8.2956, 6.4133, 0.8334, 3.0194, 0.001, 1.8722, 0.1666, 0.796,
            1.4835, 0.0614, 0.2629, 1.6483, 0.6014, 1.8729, 0.5425, 0.0912, 0.0658, 0.1542,
        )

        /** Whole days between two times, floored like Python's `timedelta.days`. */
        fun elapsedDays(from: Long, to: Long): Long = Math.floorDiv(to - from, DAY_MS)
    }
}
