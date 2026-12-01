package com.muthukumar.echo.learn

/**
 * "You caught 2 of 3": which of the model's issues my own fix already handled. An issue counts as
 * caught when my fix no longer contains the wrong part and does contain the fix (an issue that only
 * deletes words needs just the first). It is a hint for rating myself, not a grade.
 */
object Attempt {
    data class Result(val caught: List<Issue>, val missed: List<Issue>) {
        val total get() = caught.size + missed.size
    }

    fun check(original: String, attempt: String, issues: List<Issue>): Result {
        val a = attempt.trim()
        if (a.isEmpty() || a == original.trim()) return Result(emptyList(), issues)
        val (caught, missed) = issues.partition { caught(a, it) }
        return Result(caught, missed)
    }

    private fun caught(attempt: String, issue: Issue): Boolean {
        val wrong = issue.original.trim()
        val fix = issue.fix.trim()
        if (wrong.isEmpty() && fix.isEmpty()) return false
        // "discuss about" → "discuss": the fix is inside the wrong part, so look for the wrong part only.
        val wrongGone = wrong.isEmpty() || !contains(attempt, wrong)
        val fixThere = fix.isEmpty() || contains(attempt, fix)
        return wrongGone && fixThere
    }

    /** Whole-word, case-sensitive (capitalisation issues depend on case). Punctuation: plain search. */
    fun contains(text: String, part: String): Boolean {
        val startsWord = part.first().isLetterOrDigit()
        val endsWord = part.last().isLetterOrDigit()
        var from = 0
        while (true) {
            val i = text.indexOf(part, from)
            if (i < 0) return false
            val okStart = !startsWord || i == 0 || !text[i - 1].isLetterOrDigit()
            val end = i + part.length
            val okEnd = !endsWord || end == text.length || !text[end].isLetterOrDigit()
            if (okStart && okEnd) return true
            from = i + 1
        }
    }
}
