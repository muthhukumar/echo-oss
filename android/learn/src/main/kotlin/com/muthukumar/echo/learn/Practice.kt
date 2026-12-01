package com.muthukumar.echo.learn

/** `drills/{drillId}`, written by the MCP server; its card is `drill-{drillId}`. */
data class Drill(val id: String, val tag: String, val prompt: String, val answer: String, val explanation: String, val createdAt: Long)

/** `reports/{weekStart}`, written by the MCP server. */
data class WeeklyReport(val weekStart: String, val markdown: String, val focusTags: List<String>, val createdAt: Long)

/**
 * Drills come in two kinds (same rule as the MCP server): a fill-in drill has one `___` in the
 * prompt and its answer is the missing words; a fix drill is a sentence with one mistake and its
 * answer is the corrected sentence.
 */
object Drills {
    const val GAP = "___"

    fun cardId(drillId: String) = "drill-$drillId"
    fun drillId(cardId: String) = cardId.removePrefix("drill-")
    fun isGap(prompt: String) = GAP in prompt

    /** The prompt with the answer in the gap, and where the answer sits (for highlighting). */
    fun filled(prompt: String, answer: String): Pair<String, IntRange?> {
        val i = prompt.indexOf(GAP)
        if (i < 0) return answer to null
        val text = prompt.substring(0, i) + answer + prompt.substring(i + GAP.length)
        return text to (i until i + answer.length)
    }

    /** Case, curly quotes, spacing and a final full stop don't matter. */
    fun isRight(prompt: String, answer: String, attempt: String): Boolean {
        val a = norm(attempt)
        if (a.isEmpty()) return false
        if (a == norm(answer)) return true
        // A fill-in answered with the whole sentence counts too.
        return isGap(prompt) && a == norm(filled(prompt, answer).first)
    }

    private fun norm(s: String) = s.replace('’', '\'').replace('‘', '\'').replace('“', '"').replace('”', '"')
        .replace(Regex("\\s+"), " ").trim().trimEnd('.', '!', '?').trim().lowercase()
}

/**
 * Spelling cards from the keyboard's autocorrect log: a word autocorrect fixed in at least
 * [MIN_ENTRIES] different messages becomes a card (front = how I usually type it, back = the
 * right spelling). Same card id as the MCP server's spelling cards, so the two never duplicate.
 */
object SpellingCards {
    const val MIN_ENTRIES = 3
    const val WINDOW_DAYS = 60L

    /** Same as the MCP server's `cardSlug`. */
    fun slug(word: String) = word.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), "_").take(100)
    fun cardId(typed: String) = "spelling-${slug(typed)}"

    data class Candidate(val typed: String, val corrected: String, val entries: Int)

    private val WORD = Regex("^[\\p{L}]+(?:['’][\\p{L}]+)*$")

    fun candidates(entries: List<Entry>, existing: List<Card>, now: Long): List<Candidate> {
        val since = now - WINDOW_DAYS * 86_400_000L
        val taken = existing.filter { it.type == CardType.SPELLING }.flatMap { listOf(it.id, "word:" + it.back.lowercase()) }.toHashSet()
        // corrected word → (typed form → entry ids)
        val byWord = HashMap<String, HashMap<String, HashSet<String>>>()
        val shown = HashMap<String, String>()
        for (e in entries) {
            if (e.createdAt < since) continue
            for (a in e.autocorrections) {
                val typed = a.typed.trim()
                val right = a.corrected.trim()
                if (right.length < 3 || !WORD.matches(typed) || !WORD.matches(right)) continue
                if (typed.equals(right, ignoreCase = true)) continue
                val key = right.lowercase()
                shown.putIfAbsent(key, right)
                byWord.getOrPut(key) { HashMap() }.getOrPut(typed.lowercase()) { HashSet() } += e.id
            }
        }
        return byWord.mapNotNull { (key, forms) ->
            val n = forms.values.flatten().toSet().size
            if (n < MIN_ENTRIES) return@mapNotNull null
            val typed = forms.entries.sortedWith(compareBy({ -it.value.size }, { it.key })).first().key
            if (cardId(typed) in taken || "word:$key" in taken) return@mapNotNull null
            Candidate(typed, shown.getValue(key), n)
        }.sortedWith(compareBy({ -it.entries }, { it.corrected }))
    }

    fun card(c: Candidate, now: Long) = Card(
        id = cardId(c.typed), type = CardType.SPELLING, entryId = null,
        front = c.typed, back = c.corrected, tags = listOf("spelling"), srs = Srs(due = now), createdAt = now,
    )
}

/** The small Markdown subset the weekly report uses: `##`/`###` headings, bullets, numbered lines, paragraphs, **bold**. */
object ReportMarkdown {
    data class Span(val text: String, val bold: Boolean)
    sealed interface Block {
        data class Heading(val level: Int, val spans: List<Span>) : Block
        data class Bullet(val marker: String, val spans: List<Span>) : Block
        data class Para(val spans: List<Span>) : Block
    }

    private val HEADING = Regex("^(#{1,6})\\s+(.*)$")
    private val BULLET = Regex("^\\s*([-*•]|\\d+[.)])\\s+(.*)$")

    fun parse(md: String): List<Block> {
        val out = ArrayList<Block>()
        val para = StringBuilder()
        fun flush() { if (para.isNotBlank()) out += Block.Para(spans(para.toString().trim())); para.clear() }
        for (raw in md.replace("\r\n", "\n").lines()) {
            val line = raw.trimEnd()
            val h = HEADING.find(line.trim())
            val b = BULLET.find(line)
            when {
                line.isBlank() -> flush()
                h != null -> { flush(); out += Block.Heading(h.groupValues[1].length.coerceIn(1, 3), spans(h.groupValues[2].trim().trimEnd('#').trim())) }
                b != null -> { flush(); val m = b.groupValues[1]; out += Block.Bullet(if (m[0].isDigit()) m.trimEnd(')').trimEnd('.') + "." else "•", spans(b.groupValues[2].trim())) }
                else -> { if (para.isNotEmpty()) para.append(' '); para.append(line.trim()) }
            }
        }
        flush()
        return out
    }

    /** `**bold**` (and `__bold__`); backticks and single `*` / `_` emphasis are dropped. */
    fun spans(text: String): List<Span> {
        val out = ArrayList<Span>()
        val parts = Regex("\\*\\*(.+?)\\*\\*|__(.+?)__").findAll(text)
        var at = 0
        fun plain(s: String) { val t = s.replace("`", "").replace(Regex("(?<![\\p{L}\\p{N}])[*_](\\S(?:.*?\\S)?)[*_](?![\\p{L}\\p{N}])"), "$1"); if (t.isNotEmpty()) out += Span(t, false) }
        for (m in parts) {
            plain(text.substring(at, m.range.first))
            out += Span((m.groups[1] ?: m.groups[2])!!.value.replace("`", ""), true)
            at = m.range.last + 1
        }
        plain(text.substring(at))
        return out
    }
}
