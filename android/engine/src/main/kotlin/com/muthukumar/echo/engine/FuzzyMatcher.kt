package com.muthukumar.echo.engine

/**
 * Finds dictionary words close to what was typed, with a typing-aware edit distance
 * (Damerau-Levenshtein walked over the dictionary trie, pruned when a row exceeds the budget).
 *
 * Costs reflect how people actually mistype on a phone:
 * - a neighbouring key instead of the right one is cheaper than a random letter;
 * - a doubled or missing double letter ("lettter", "leter") is cheap;
 * - swapped letters ("recieve") count as one cheap edit;
 * - a missing apostrophe ("dont") is almost free;
 * - accents can be skipped ("cafe" → "café").
 */
class FuzzyMatcher(private val dict: Dictionary, private val proximity: Map<Char, Set<Char>> = Layouts.proximity) {

    data class Match(val wordIndex: Int, val cost: Float)

    /**
     * Words within [maxCost] of [typed]. Subtrees whose most frequent word is below [minFreq] are
     * skipped, which keeps the walk short: rare words are never good autocorrections anyway.
     */
    fun search(typed: String, maxCost: Float, limit: Int = 24, minFreq: Int = 0): List<Match> {
        val t = Dictionary.normalize(typed)
        val n = t.length
        if (n == 0) return emptyList()
        val found = HashMap<Int, Float>()
        // rows[d] is the DP row at trie depth d; prevChar[d] the trie char at depth d.
        val maxDepth = n + 3
        val rows = Array(maxDepth + 2) { FloatArray(n + 1) }
        val chars = CharArray(maxDepth + 2)
        // Deleting typed letters; a letter that repeats the previous one is cheaper to delete.
        rows[0][0] = 0f
        for (j in 1..n) rows[0][j] = rows[0][j - 1] + if (j >= 2 && t[j - 1] == t[j - 2]) DEL_DOUBLE else DEL

        fun visit(node: Int, depth: Int) {
            if (dict.maxFreqOf(node) < minFreq) return
            val prev = rows[depth - 1]
            val row = rows[depth]
            val c = dict.charOf(node)
            chars[depth] = c
            val pc = if (depth >= 2) chars[depth - 1] else '\u0000'
            // Inserting a trie char the user did not type.
            val insCost = when {
                c == '\'' || c == '-' || c == '.' -> INS_PUNCT
                c == pc -> INS_DOUBLE
                else -> INS
            }
            row[0] = prev[0] + insCost
            var rowMin = row[0]
            for (j in 1..n) {
                val tc = t[j - 1]
                val sub = prev[j - 1] + subCost(tc, c)
                val ins = prev[j] + insCost
                val delCost = if (j >= 2 && tc == t[j - 2]) DEL_DOUBLE else DEL
                val del = row[j - 1] + delCost
                var best = minOf(sub, ins, del)
                if (j >= 2 && depth >= 2 && tc == pc && t[j - 2] == c && tc != c) {
                    best = minOf(best, rows[depth - 2][j - 2] + TRANSPOSE)
                }
                row[j] = best
                if (best < rowMin) rowMin = best
            }
            if (rowMin > maxCost) return
            val w = dict.bestWordAt(node)
            if (w >= 0 && row[n] <= maxCost && !dict.isOffensive(w)) {
                val old = found[w]
                if (old == null || row[n] < old) found[w] = row[n]
            }
            if (depth >= maxDepth) return
            for (slot in dict.childrenOf(node)) visit(dict.childAt(slot), depth + 1)
        }
        for (slot in dict.childrenOf(dict.root)) visit(dict.childAt(slot), 1)
        return found.entries
            .sortedWith(compareBy<Map.Entry<Int, Float>> { it.value }.thenByDescending { dict.freq(it.key) })
            .take(limit)
            .map { Match(it.key, it.value) }
    }

    private fun subCost(typed: Char, actual: Char): Float {
        if (typed == actual) return 0f
        if (stripAccent(actual) == typed) return ACCENT
        val near = proximity[typed]
        if (near != null && actual in near) return SUB_NEAR
        return if (typed in VOWELS && actual in VOWELS) SUB_VOWEL else SUB
    }

    companion object {
        const val SUB = 1.0f
        const val SUB_NEAR = 0.55f
        const val SUB_VOWEL = 0.65f
        private const val VOWELS = "aeiou"
        const val INS = 1.0f
        const val INS_DOUBLE = 0.45f
        const val INS_PUNCT = 0.15f
        const val DEL = 1.0f
        const val DEL_DOUBLE = 0.45f
        const val TRANSPOSE = 0.6f
        const val ACCENT = 0.1f

        fun stripAccent(c: Char): Char = when (c) {
            'à', 'á', 'â', 'ä', 'ã', 'å', 'ā' -> 'a'
            'ç', 'ć', 'č' -> 'c'
            'è', 'é', 'ê', 'ë', 'ē', 'ę', 'ė' -> 'e'
            'î', 'ï', 'í', 'ī', 'į', 'ì' -> 'i'
            'ñ', 'ń' -> 'n'
            'ô', 'ö', 'ò', 'ó', 'ø', 'ō', 'õ' -> 'o'
            'ś', 'š' -> 's'
            'û', 'ü', 'ù', 'ú', 'ū' -> 'u'
            'ÿ' -> 'y'
            'ž', 'ź', 'ż' -> 'z'
            else -> c
        }
    }
}
