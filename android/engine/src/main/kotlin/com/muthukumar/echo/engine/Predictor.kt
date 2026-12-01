package com.muthukumar.echo.engine

import kotlin.math.ln

enum class AutocorrectStrength { OFF, MODEST, AGGRESSIVE }

data class Candidate(val word: String, val score: Double, val kind: Kind, val personal: Boolean = false) {
    enum class Kind { TYPED, EXACT, COMPLETION, CORRECTION, NEXT_WORD, GESTURE }
}

/**
 * Suggestions for the word being typed.
 *
 * @property commit what the space bar commits: the autocorrection if there is one, else the typed text.
 * @property autoCorrection set when space should replace the typed word.
 * @property candidates every candidate, best first (includes [commit]).
 */
data class Suggestions(
    val typed: String,
    val candidates: List<Candidate>,
    val autoCorrection: Candidate?,
) {
    val commit: String get() = autoCorrection?.word ?: typed

    /** Three strip slots: left, middle (what space commits), right. Empty strings for unused slots. */
    fun strip(): List<String> {
        val middle = commit
        val others = candidates.map { it.word }.filter { !it.equals(middle, ignoreCase = false) }.distinctBy { it.lowercase() }
            .filter { !it.equals(middle, ignoreCase = true) }
        val left = if (autoCorrection != null) typed else others.getOrNull(0)
        val right = if (autoCorrection != null) others.firstOrNull { !it.equals(typed, true) } else others.getOrNull(1)
        return listOf(left ?: "", middle, right ?: "")
    }

    companion object { val EMPTY = Suggestions("", emptyList(), null) }
}

class Predictor(val dict: Dictionary, val history: UserHistory) {
    private val fuzzy = FuzzyMatcher(dict)

    /** One score for "how likely is [word] here", shared by completion, correction, next word and swipe. */
    fun lm(word: String, prev1: String?, prev2: String?): Double {
        val idx = dict.lookup(word)
        var s = when {
            idx >= 0 -> dict.freq(idx) / 255.0 * 10.0
            history.isLearned(word) -> 5.0
            else -> 0.5
        }
        s += 1.8 * ln(1 + history.unigramWeight(word))
        s += 2.6 * ln(1 + history.bigramWeight(prev1, word))
        s += 2.6 * ln(1 + history.trigramWeight(prev2, prev1, word))
        if (prev1 != null && prev1 != UserHistory.SENTENCE_START) s += 1.3 * bundledBigrams(prev1)[Dictionary.normalize(word)].let { it ?: 0 }
        return s
    }

    /** Bundled next words for [prev], cached for the previous word being scored (one lookup per keystroke). */
    @Volatile private var bigramCache: Pair<String, Map<String, Int>> = "" to emptyMap()

    private fun bundledBigrams(prev: String): Map<String, Int> {
        val key = Dictionary.normalize(prev)
        val c = bigramCache
        if (c.first == key) return c.second
        val m = HashMap<String, Int>()
        for ((w, s) in dict.bigramsAfter(prev)) {
            val k = Dictionary.normalize(dict.words[w])
            if ((m[k] ?: 0) < s) m[k] = s
        }
        bigramCache = key to m
        return m
    }

    /** True when [word] is known: in the dictionary or a learned personal word. */
    fun isKnown(word: String): Boolean = dict.contains(word) || history.isLearned(word)

    fun suggest(
        typed: String,
        prev1: String?,
        prev2: String?,
        strength: AutocorrectStrength = AutocorrectStrength.MODEST,
        noCorrect: Set<String> = emptySet(),
    ): Suggestions {
        if (typed.isEmpty()) return Suggestions("", nextWords(prev1, prev2).map { Candidate(it, 0.0, Candidate.Kind.NEXT_WORD) }, null)
        val key = Dictionary.normalize(typed)
        val best = HashMap<String, Candidate>()
        fun offer(word: String, score: Double, kind: Candidate.Kind, personal: Boolean = false) {
            val k = Dictionary.normalize(word)
            val old = best[k]
            if (old == null || old.score < score) best[k] = Candidate(word, score, kind, personal)
        }

        // Completions from the dictionary and from personal words.
        for (w in dict.completions(typed, 24)) {
            val word = dict.words[w]
            val extra = word.length - typed.length
            val kind = if (extra == 0) Candidate.Kind.EXACT else Candidate.Kind.COMPLETION
            offer(word, lm(word, prev1, prev2) - 0.3 * extra + if (extra == 0) EXACT_BONUS else 0.0, kind)
        }
        for (word in history.learnedWithPrefix(typed)) {
            val extra = word.length - typed.length
            val kind = if (extra == 0) Candidate.Kind.EXACT else Candidate.Kind.COMPLETION
            offer(word, lm(word, prev1, prev2) - 0.3 * extra + if (extra == 0) EXACT_BONUS else 0.0, kind, personal = !dict.contains(word))
        }
        if (prev1 != null) {
            for (k in history.successors(prev2, prev1)) if (k.startsWith(key) && history.isLearned(k)) {
                val word = history.spelling(k) ?: k
                offer(word, lm(word, prev1, prev2) - 0.3 * (word.length - typed.length), Candidate.Kind.COMPLETION, !dict.contains(word))
            }
        }

        // Corrections for typos.
        val maxCost = when {
            typed.length <= 2 -> 0.6f
            typed.length <= 4 -> 1.2f
            typed.length <= 7 -> 1.7f
            else -> 2.1f
        }
        val corrections = if (typed.length >= 2) fuzzy.search(typed, maxCost, minFreq = CORRECTION_MIN_FREQ) else emptyList()
        for (m in corrections) {
            val word = dict.words[m.wordIndex]
            if (Dictionary.normalize(word) == key) continue
            offer(word, lm(word, prev1, prev2) - COST_WEIGHT * m.cost, Candidate.Kind.CORRECTION)
        }

        val exactKnown = isKnown(typed)
        val ranked = best.values.sortedByDescending { it.score }.map { matchCase(it, typed) }
        val auto = if (exactKnown) caseFix(typed, strength, noCorrect) else autoCorrect(typed, ranked, strength, noCorrect)
        val list = if (exactKnown || ranked.any { Dictionary.normalize(it.word) == key }) ranked
        else listOf(Candidate(typed, Double.NEGATIVE_INFINITY, Candidate.Kind.TYPED)) + ranked
        return Suggestions(typed, list, auto)
    }

    /**
     * Only the space-bar decision: what [typed] becomes, or null to keep it. Cheaper than [suggest]:
     * a known word needs no typo search at all, which is the common case.
     */
    fun autoCorrection(
        typed: String,
        prev1: String?,
        prev2: String?,
        strength: AutocorrectStrength = AutocorrectStrength.MODEST,
        noCorrect: Set<String> = emptySet(),
    ): Candidate? {
        if (strength == AutocorrectStrength.OFF || typed.isEmpty()) return null
        if (isKnown(typed)) return caseFix(typed, strength, noCorrect)
        if (typed in noCorrect || history.count(typed) >= UserHistory.NEVER_CORRECT_AFTER) return null
        return suggest(typed, prev1, prev2, strength, noCorrect).autoCorrection
    }

    /**
     * When the typed word is a known word in the wrong case and the dictionary only knows it
     * capitalised ("i" → "I", "monday" → "Monday"), fix the case on space.
     */
    private fun caseFix(typed: String, strength: AutocorrectStrength, noCorrect: Set<String>): Candidate? {
        if (strength == AutocorrectStrength.OFF || typed in noCorrect) return null
        if (typed.any { it.isUpperCase() }) return null
        val personal = history.spelling(typed)
        if (personal != null && history.count(typed) >= UserHistory.NEVER_CORRECT_AFTER && personal == typed) return null
        val spellings = dict.spellings(typed).map { dict.words[it] }
        if (spellings.isEmpty() || spellings.any { it == typed }) return null
        val fixed = spellings.first()
        return if (fixed != typed) Candidate(fixed, 0.0, Candidate.Kind.CORRECTION) else null
    }

    private fun autoCorrect(typed: String, ranked: List<Candidate>, strength: AutocorrectStrength, noCorrect: Set<String>): Candidate? {
        if (strength == AutocorrectStrength.OFF) return null
        if (typed in noCorrect) return null
        if (history.count(typed) >= UserHistory.NEVER_CORRECT_AFTER) return null
        // Modest: once you have kept a word (undid the correction, or typed it with autocorrect off),
        // trust it. That spares Tanglish words and names from the second use on.
        if (strength == AutocorrectStrength.MODEST && history.count(typed) >= 1) return null
        val minLen = if (strength == AutocorrectStrength.AGGRESSIVE) 2 else 3
        if (typed.length < minLen) return null
        if (typed.any { it.isDigit() }) return null
        if (typed.length > 1 && typed.all { !it.isLetter() || it.isUpperCase() }) return null // NASA, OK
        val top = ranked.firstOrNull { it.kind == Candidate.Kind.CORRECTION || it.kind == Candidate.Kind.EXACT } ?: return null
        if (top.kind != Candidate.Kind.CORRECTION) return null
        // The correction has to clearly beat the typed text being a rare word or a name.
        val threshold = if (strength == AutocorrectStrength.AGGRESSIVE) AGGRESSIVE_MIN_SCORE else MODEST_MIN_SCORE
        return if (top.score >= threshold) top else null
    }

    /** Up to [limit] next words after a space, from personal n-grams, bundled bigrams and a fallback. */
    fun nextWords(prev1: String?, prev2: String?, limit: Int = 3): List<String> {
        val p1 = prev1 ?: UserHistory.SENTENCE_START
        val cands = LinkedHashMap<String, Double>()
        fun offer(word: String) {
            val k = Dictionary.normalize(word)
            if (k == UserHistory.SENTENCE_START || cands.containsKey(k)) return
            if (!isKnown(word)) return
            cands[k] = lm(word, p1, prev2)
        }
        history.successors(prev2, p1).forEach { offer(history.spelling(it) ?: it) }
        if (p1 != UserHistory.SENTENCE_START) dict.bigramsAfter(p1).forEach { (w, _) -> offer(dict.words[w]) }
        val fallback = if (p1 == UserHistory.SENTENCE_START) START_FALLBACK else MID_FALLBACK
        if (cands.size < limit) fallback.forEach { offer(it) }
        return cands.entries.sortedByDescending { it.value }.take(limit).map { e ->
            val idx = dict.lookup(e.key)
            history.spelling(e.key)?.takeIf { idx < 0 } ?: if (idx >= 0) dict.words[idx] else e.key
        }
    }

    /** Typed "Tomorow" → "Tomorrow"; typed "TOMOROW" → "TOMORROW". Keeps "iPhone" and "I". */
    private fun matchCase(c: Candidate, typed: String): Candidate {
        if (typed.isEmpty()) return c
        val word = when {
            typed.length > 1 && typed.all { !it.isLetter() || it.isUpperCase() } -> c.word.uppercase()
            typed[0].isUpperCase() && c.word[0].isLowerCase() -> c.word.replaceFirstChar { it.uppercaseChar() }
            else -> c.word
        }
        return if (word == c.word) c else c.copy(word = word)
    }

    companion object {
        const val EXACT_BONUS = 2.0
        /** Corrections come only from words at least this frequent (log scale 0–255). */
        const val CORRECTION_MIN_FREQ = 60
        const val COST_WEIGHT = 3.0
        const val MODEST_MIN_SCORE = 2.0
        const val AGGRESSIVE_MIN_SCORE = 0.8
        val START_FALLBACK = listOf("I", "The", "Hi", "Thanks", "Ok")
        val MID_FALLBACK = listOf("the", "to", "and", "a", "I")
    }
}
