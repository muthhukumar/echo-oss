package com.muthukumar.echo.capture

import java.security.MessageDigest

/**
 * Decides what happens to a captured message, on the device, before anything is uploaded:
 * [Verdict.Kind.UPLOAD] (sent for correction), [Verdict.Kind.LOCAL] (counted here, never uploaded,
 * e.g. mostly Tanglish) or [Verdict.Kind.SKIP] (not saved: too short, a URL, an OTP, code…).
 *
 * [minWords] and [englishRatio] are user settings; the rest comes from [rules].
 */
class EntryFilter(
    private val rules: CaptureRules = CaptureRules.bundled,
    private val minWords: Int = rules.minWords,
    private val englishRatio: Double = rules.englishRatio,
    private val isEnglishWord: (String) -> Boolean,
) {
    data class Verdict(
        val kind: Kind,
        /** Null for uploads; otherwise the rule, matching the names in the shared fixtures. */
        val reason: String?,
        /** Trimmed, at most `maxChars` long. */
        val text: String,
        val wordCount: Int,
        /** Share of words (with letters) found in the English dictionary, 0–1. */
        val englishScore: Double,
    ) {
        enum class Kind { UPLOAD, LOCAL, SKIP }
    }

    private val word = Regex(rules.wordPattern)
    private val skips = rules.skipPatterns.map { (name, p) -> name to Regex(p) }
    private val symbols = rules.codeSymbols.toSet()

    fun check(raw: String): Verdict {
        val text = raw.trim().take(rules.maxChars)
        val words = word.findAll(text).map { it.value }.toList()
        val lettered = words.filter { w -> w.any { it.isLetter() } }
        val english = lettered.count { isEnglish(it) }
        val score = if (lettered.isEmpty()) 0.0 else english.toDouble() / lettered.size
        fun v(kind: Verdict.Kind, reason: String?) = Verdict(kind, reason, text, words.size, score)

        if (text.isEmpty()) return v(Verdict.Kind.SKIP, "empty")
        skips.firstOrNull { (_, re) -> re.matches(text) }?.let { return v(Verdict.Kind.SKIP, it.first) }
        val visible = text.count { !it.isWhitespace() }
        if (visible > 0 && text.count { it in symbols }.toDouble() / visible >= rules.codeSymbolRatio) return v(Verdict.Kind.SKIP, "code")
        if (words.size < minWords) return v(Verdict.Kind.SKIP, "too-short")
        if (score < englishRatio) return v(Verdict.Kind.LOCAL, "not-english")
        return v(Verdict.Kind.UPLOAD, null)
    }

    private fun isEnglish(w: String): Boolean {
        val n = w.replace('’', '\'').trim('\'', '-')
        if (n.isEmpty()) return false
        if (isEnglishWord(n) || isEnglishWord(n.lowercase())) return true
        // Possessives and contractions the list may not hold: "Ravi's", "teams'".
        val stem = n.removeSuffix("'s").removeSuffix("'")
        return stem != n && stem.isNotEmpty() && (isEnglishWord(stem) || isEnglishWord(stem.lowercase()))
    }

    companion object {
        /** Dedupe key: SHA-256 of the trimmed text with whitespace collapsed. */
        fun hash(text: String): String {
            val norm = text.trim().replace(Regex("\\s+"), " ")
            return MessageDigest.getInstance("SHA-256").digest(norm.toByteArray()).joinToString("") { "%02x".format(it) }
        }
    }
}

/** Same text from the same app within [windowMs] is saved once. */
class Deduper(private val windowMs: Long, private val clock: () -> Long) {
    private val seen = LinkedHashMap<String, Long>()

    /** True the first time; false for a repeat inside the window (counted from the first one). */
    @Synchronized
    fun firstTime(appId: String, hash: String): Boolean {
        val now = clock()
        seen.entries.removeAll { now - it.value >= windowMs }
        val key = "$appId\u0000$hash"
        if (key in seen) return false
        seen[key] = now
        return true
    }
}
