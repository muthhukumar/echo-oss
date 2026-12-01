package com.muthukumar.echo.learn

import java.time.LocalDate

/**
 * The widget's "phrase of the day": one phrasebook phrase per day, rotating; with an empty
 * phrasebook, the natural version of the latest corrected message that had something to fix.
 * Returns the phrase and where it came from.
 */
object PhraseOfTheDay {
    fun pick(phrases: List<Phrase>, entries: List<Entry>, day: LocalDate): Pair<String, String>? {
        val usable = phrases.filter { it.text.isNotBlank() }.sortedBy { it.createdAt }
        if (usable.isNotEmpty()) return usable[Math.floorMod(day.toEpochDay(), usable.size.toLong()).toInt()].text to "From your phrasebook"
        val e = entries.filter { it.correction != null && it.correction.natural.isNotBlank() && it.correction.natural.trim() != it.text.trim() }
            .maxByOrNull { it.createdAt } ?: return null
        return e.correction!!.natural to "Natural version · ${e.appName}"
    }
}
