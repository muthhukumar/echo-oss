package com.muthukumar.echo.learn

/**
 * The learning data as the app sees it. These mirror the Firestore documents under `users/{uid}`
 * (see requirement.md, "Firestore data model"); the data module maps documents to these.
 * Times are epoch milliseconds.
 */

enum class Severity { MAJOR, MINOR, STYLE;
    companion object { fun of(s: String?) = entries.firstOrNull { it.name.equals(s, true) } ?: MINOR }
}

data class Issue(val original: String, val fix: String, val tag: String, val severity: Severity, val why: String) {
    /** Style issues are not counted as errors in the stats (same rule as the MCP server). */
    val countsAsError get() = severity != Severity.STYLE
}

data class Correction(
    val minimal: String,
    val natural: String,
    val tags: List<String>,
    val issues: List<Issue>,
    val score: Int,
    val model: String?,
    val correctedAt: Long,
)

enum class EntryStatus { PENDING, PROCESSING, CORRECTED, SKIPPED, ERROR,
    /** Still on the phone: not signed in, or not uploaded yet. Not a Firestore status. */
    LOCAL;
    companion object { fun of(s: String?) = entries.firstOrNull { it.name.equals(s, true) } ?: PENDING }
}

data class Autocorrection(val typed: String, val corrected: String)

data class Entry(
    val id: String,
    val text: String,
    val source: String,
    val appId: String,
    val appName: String,
    val createdAt: Long,
    val wordCount: Int,
    val status: EntryStatus,
    val correction: Correction? = null,
    val autocorrections: List<Autocorrection> = emptyList(),
    val backspaces: Int = 0,
    val swipedWords: Int = 0,
    val durationMs: Long = 0,
    val starred: Boolean = false,
    val skipReason: String? = null,
    val errorMessage: String? = null,
)

enum class CardType { SENTENCE, SPELLING, PHRASE, DRILL;
    companion object { fun of(s: String?) = entries.firstOrNull { it.name.equals(s, true) } ?: SENTENCE }
}

/** FSRS memory state. `reps == 0` means the card has never been reviewed (a new card). */
data class Srs(
    val due: Long,
    val stability: Double = 0.0,
    val difficulty: Double = 0.0,
    val reps: Int = 0,
    val lapses: Int = 0,
    val lastReviewedAt: Long? = null,
) {
    val isNew get() = reps == 0
}

data class Card(
    val id: String,
    val type: CardType,
    val entryId: String?,
    val front: String,
    val back: String,
    val tags: List<String>,
    val srs: Srs,
    val createdAt: Long,
)

/** `stats/{yyyy-mm-dd}`: written by the MCP server, except `reviewsDone` (the app). */
data class DayStats(
    val day: String,
    val entries: Int = 0,
    val words: Int = 0,
    val errorsByTag: Map<String, Int> = emptyMap(),
    val errorsPer100Words: Double = 0.0,
    val reviewsDone: Int = 0,
) {
    val errors get() = errorsByTag.values.sum()
}

data class Phrase(val id: String, val text: String, val fromEntryId: String?, val note: String, val createdAt: Long)

data class Review(val cardId: String, val rating: Rating, val reviewedAt: Long, val wasNew: Boolean)
