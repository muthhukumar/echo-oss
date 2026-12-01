package com.muthukumar.echo.learn

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToInt

/**
 * The numbers on Home and Insights. Trend and tag totals come only from the `stats/{day}`
 * documents (so Insights always match them); repeated mistakes, misspellings, unique words and
 * per-app numbers come from the entries themselves. Weeks start on Monday.
 */
object Insights {
    enum class Range(val label: String, val weeks: Int?) { WEEKS_8("8 wk", 8), MONTHS_6("6 mo", 26), ALL("All", null) }

    data class Week(val start: LocalDate, val entries: Int, val words: Int, val errors: Int) {
        /** Rounded to 2 decimals, the same way the MCP server rounds a day's `errorsPer100Words`. */
        val per100: Double get() = per100(errors, words)
    }

    data class Repeated(val original: String, val fix: String, val tag: String, val count: Int)
    data class Misspelled(val word: String, val count: Int)
    data class AppStats(val appName: String, val entries: Int, val words: Int, val errors: Int) {
        val per100 get() = per100(errors, words)
    }
    data class Focus(val tag: String, val count: Int)

    fun per100(errors: Int, words: Int): Double = if (words <= 0) 0.0 else (errors.toDouble() / words * 10_000).roundToInt() / 100.0

    fun weekStart(d: LocalDate): LocalDate = d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    fun day(at: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()

    /** First day of the range; for ALL, the Monday of the oldest stats day (or this week). */
    fun rangeStart(range: Range, today: LocalDate, stats: List<DayStats>): LocalDate {
        val thisWeek = weekStart(today)
        return when (val w = range.weeks) {
            null -> stats.mapNotNull { runCatching { LocalDate.parse(it.day) }.getOrNull() }.minOrNull()?.let(::weekStart)?.coerceAtMost(thisWeek) ?: thisWeek
            else -> thisWeek.minusWeeks((w - 1).toLong())
        }
    }

    /** One bar per week from the range start to this week, empty weeks included. */
    fun weekly(stats: List<DayStats>, today: LocalDate, range: Range): List<Week> {
        val start = rangeStart(range, today, stats)
        val byWeek = stats.mapNotNull { s -> runCatching { LocalDate.parse(s.day) }.getOrNull()?.let { weekStart(it) to s } }
            .groupBy({ it.first }, { it.second })
        val out = ArrayList<Week>()
        var w = start
        val last = weekStart(today)
        while (!w.isAfter(last)) {
            val days = byWeek[w].orEmpty()
            out += Week(w, days.sumOf { it.entries }, days.sumOf { it.words }, days.sumOf { it.errors })
            w = w.plusWeeks(1)
        }
        return out
    }

    /** Change from the first to the last week that has words, as a fraction (-0.4 = 40% fewer). */
    fun trend(weeks: List<Week>): Double? {
        val withWords = weeks.filter { it.words > 0 }
        if (withWords.size < 2) return null
        val first = withWords.first().per100
        if (first == 0.0) return null
        return (withWords.last().per100 - first) / first
    }

    fun tagTotals(stats: List<DayStats>, from: LocalDate): List<Pair<String, Int>> {
        val totals = HashMap<String, Int>()
        for (s in stats) {
            val d = runCatching { LocalDate.parse(s.day) }.getOrNull() ?: continue
            if (d.isBefore(from)) continue
            for ((t, n) in s.errorsByTag) totals[t] = (totals[t] ?: 0) + n
        }
        return totals.entries.filter { it.value > 0 }.sortedWith(compareBy({ -it.value }, { it.key })).map { it.key to it.value }
    }

    /** This week's most frequent error tag. */
    fun focus(stats: List<DayStats>, today: LocalDate): Focus? =
        tagTotals(stats, weekStart(today)).firstOrNull()?.let { Focus(it.first, it.second) }

    /** Consecutive days with at least one review, ending today (or yesterday if today has none yet). */
    fun streak(stats: List<DayStats>, today: LocalDate): Int {
        val reviewed = stats.filter { it.reviewsDone > 0 }.mapNotNull { runCatching { LocalDate.parse(it.day) }.getOrNull() }.toSet()
        var d = if (today in reviewed) today else today.minusDays(1)
        var n = 0
        while (d in reviewed) { n++; d = d.minusDays(1) }
        return n
    }

    private fun inRange(e: Entry, from: LocalDate, zone: ZoneId) = !day(e.createdAt, zone).isBefore(from)

    /** The same wrong → right change made in two or more messages. */
    fun repeated(entries: List<Entry>, from: LocalDate, zone: ZoneId, limit: Int = 5): List<Repeated> {
        val counts = LinkedHashMap<Pair<String, String>, Pair<Issue, Int>>()
        for (e in entries) {
            if (!inRange(e, from, zone)) continue
            for (i in e.correction?.issues.orEmpty()) {
                if (!i.countsAsError) continue
                val key = i.original.trim().lowercase() to i.fix.trim().lowercase()
                counts[key] = (counts[key]?.first ?: i) to ((counts[key]?.second ?: 0) + 1)
            }
        }
        return counts.values.filter { it.second >= 2 }.sortedByDescending { it.second }.take(limit)
            .map { (i, n) -> Repeated(i.original.trim(), i.fix.trim(), i.tag, n) }
    }

    /** Words autocorrect fixed most often (the keyboard's autocorrect log on each entry). */
    fun misspelled(entries: List<Entry>, from: LocalDate, zone: ZoneId, limit: Int = 8): List<Misspelled> {
        val counts = HashMap<String, Int>()
        for (e in entries) {
            if (!inRange(e, from, zone)) continue
            for (a in e.autocorrections) {
                val typed = a.typed.trim().lowercase()
                if (typed.isEmpty() || typed == a.corrected.trim().lowercase()) continue
                counts[typed] = (counts[typed] ?: 0) + 1
            }
        }
        return counts.entries.sortedWith(compareBy({ -it.value }, { it.key })).take(limit).map { Misspelled(it.key, it.value) }
    }

    private val WORD = Regex("""[\p{L}]+(?:['’][\p{L}]+)*""")

    /** Distinct words I used each week, from the captured messages. */
    fun uniqueWordsPerWeek(entries: List<Entry>, weeks: List<LocalDate>, zone: ZoneId): List<Int> {
        val sets = weeks.associateWith { HashSet<String>() }
        for (e in entries) {
            val set = sets[weekStart(day(e.createdAt, zone))] ?: continue
            WORD.findAll(e.text).forEach { set += it.value.lowercase() }
        }
        return weeks.map { sets.getValue(it).size }
    }

    /** Per app: messages captured, and errors per 100 words over the corrected ones. */
    fun perApp(entries: List<Entry>, from: LocalDate, zone: ZoneId): List<AppStats> =
        entries.filter { inRange(it, from, zone) }.groupBy { it.appName.ifBlank { it.appId } }.map { (app, list) ->
            val corrected = list.filter { it.correction != null }
            AppStats(app, list.size, corrected.sumOf { it.wordCount }, corrected.sumOf { e -> e.correction!!.issues.count { it.countsAsError } })
        }.sortedByDescending { it.entries }
}
