package com.muthukumar.echo.engine

import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow

/** What the strip offers in an empty field: off, the first word you usually type, or the whole opening. */
enum class OpenerMode { OFF, WORD, PHRASE }

/**
 * Openers: what you type first in an empty field, per app and time of day. In the launcher's search
 * at 9 pm that might be "youtube"; in WhatsApp at 8 am, "Good morning".
 *
 * Every opening is kept as an event (app, text, minute of the day, time). One timing rule scores
 * them everywhere: an event counts more the closer its minute of the day is to now (a Gaussian over
 * the circular day, [SIGMA_MINUTES] wide, with a small floor so all-day habits still count) and the
 * more recent it is (half weight after [HALF_LIFE_DAYS]).
 *
 * Kept in memory (the newest [MAX_EVENTS]); new events go to [listener] to be persisted.
 */
class Openers(
    private val clock: () -> Long = System::currentTimeMillis,
    private val minuteOf: (Long) -> Int = ::localMinute,
) {
    data class Event(val app: String, val text: String, val minute: Int, val at: Long)

    fun interface Listener { fun onRecorded(e: Event) }

    var listener: Listener? = null

    private val events = ArrayDeque<Event>()

    val size: Int @Synchronized get() = events.size

    /** Remember that [text] opened an empty field in [app]. Only the first [MAX_WORDS] words of the first sentence are kept. */
    @Synchronized
    fun record(app: String, text: String): Event? {
        if (app.isBlank()) return null
        val opening = opening(text) ?: return null
        val now = clock()
        val e = Event(app, opening, minuteOf(now), now)
        add(e)
        listener?.onRecorded(e)
        return e
    }

    /** Up to [limit] suggestions for an empty field in [app] right now, best first. */
    @Synchronized
    fun suggest(app: String, mode: OpenerMode, limit: Int = 3): List<String> {
        if (mode == OpenerMode.OFF || app.isBlank()) return emptyList()
        val words = rank(app) { firstWord(it) }
        if (mode == OpenerMode.WORD) return words.take(limit)
        // Phrases you repeat come first; the strip is filled with first words.
        val phrases = rank(app) { it }.filter { it.contains(' ') }
        return (phrases + words).distinctBy { it.lowercase() }.take(limit)
    }

    /** Scores of everything typed first in [app], keyed by [keyOf] of the opening. For tests and tuning. */
    @Synchronized
    fun scores(app: String, keyOf: (String) -> String = ::firstWord): Map<String, Double> {
        val now = clock()
        val m = minuteOf(now)
        val out = HashMap<String, Double>()
        for (e in events) if (e.app == app) {
            val k = keyOf(e.text).lowercase()
            out[k] = (out[k] ?: 0.0) + weight(e, now, m)
        }
        return out
    }

    private fun rank(app: String, keyOf: (String) -> String): List<String> {
        val now = clock()
        val m = minuteOf(now)
        val score = HashMap<String, Double>()
        val spelling = HashMap<String, String>()
        for (e in events) if (e.app == app) {
            val shown = keyOf(e.text)
            val k = shown.lowercase()
            score[k] = (score[k] ?: 0.0) + weight(e, now, m)
            spelling[k] = shown // events are oldest first: the latest spelling wins
        }
        return score.entries.filter { it.value >= MIN_SCORE }.sortedByDescending { it.value }.map { spelling.getValue(it.key) }
    }

    /** Load persisted events (no listener calls), oldest first. */
    @Synchronized
    fun load(rows: Iterable<Event>) { rows.sortedBy { it.at }.forEach(::add) }

    @Synchronized
    fun forgetApp(app: String) { events.removeAll { it.app == app } }

    @Synchronized
    fun clear() { events.clear() }

    private fun add(e: Event) {
        events.addLast(e)
        while (events.size > MAX_EVENTS) events.removeFirst()
    }

    companion object {
        const val MAX_WORDS = 6
        const val MAX_EVENTS = 5_000
        const val SIGMA_MINUTES = 60.0
        const val TIME_FLOOR = 0.05
        const val HALF_LIFE_DAYS = 30.0
        /** About one recent use near this time of day, or a habit spread over the day. */
        const val MIN_SCORE = 0.5

        private val SPACES = Regex("\\s+")
        private val SENTENCE_END = Regex("[.!?\\n]")

        /** The one timing rule: closeness in the day times recency. */
        fun weight(e: Event, now: Long, nowMinute: Int): Double {
            val d = abs(e.minute - nowMinute).let { min(it, 1440 - it) }.toDouble()
            val time = TIME_FLOOR + (1 - TIME_FLOOR) * exp(-d * d / (2 * SIGMA_MINUTES * SIGMA_MINUTES))
            val ageDays = (now - e.at).coerceAtLeast(0) / 86_400_000.0
            return time * 0.5.pow(ageDays / HALF_LIFE_DAYS)
        }

        /** The opening of [text]: its first sentence or line, at most [MAX_WORDS] words, or null if it has no letters. */
        fun opening(text: String): String? {
            val first = text.split(SENTENCE_END, limit = 2)[0].trim()
            val words = first.split(SPACES).filter { it.isNotEmpty() }.take(MAX_WORDS)
            val s = words.joinToString(" ").trimEnd(',', ';', ':')
            return s.takeIf { t -> t.any { it.isLetterOrDigit() } }
        }

        fun firstWord(text: String): String = text.substringBefore(' ').trimEnd(',', ';', ':')

        fun localMinute(at: Long): Int = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).let { it.hour * 60 + it.minute }
    }
}
