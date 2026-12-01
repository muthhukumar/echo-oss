package com.muthukumar.echo.engine

import java.util.TreeMap
import kotlin.math.max
import kotlin.math.pow

/**
 * Personal language model: unigram, bigram and trigram counts of the words you commit, each with
 * the time it was last used so old habits fade (recency weighting).
 *
 * Kept fully in memory for the typing path. Every change is reported to [listener], which the data
 * module uses to persist rows in Room in the background.
 *
 * Personal dictionary rule: a word that is not in the main dictionary becomes a learned word after
 * it has been committed [LEARN_AFTER] times (or when added by hand).
 */
class UserHistory(private val clock: () -> Long = System::currentTimeMillis) {

    class Stat(var count: Int, var lastUsed: Long, var spelling: String)

    enum class Order { UNI, BI, TRI }

    /** One persisted row. [key] is normalized; n-gram parts are joined with [SEP]. */
    data class Row(val order: Order, val key: String, val spelling: String, val count: Int, val lastUsed: Long)

    interface Listener {
        fun onChanged(row: Row)
        fun onRemoved(order: Order, key: String)
        fun onCleared()
    }

    var listener: Listener? = null

    private val uni = HashMap<String, Stat>()
    private val bi = HashMap<String, Stat>()
    private val tri = HashMap<String, Stat>()
    /** prev → next words (normalized) for next-word prediction. */
    private val nextOf = HashMap<String, MutableSet<String>>()
    /** "prev2 SEP prev1" → next words. */
    private val nextOf2 = HashMap<String, MutableSet<String>>()
    /** normalized → present for prefix scans. */
    private val sortedWords = TreeMap<String, Stat>()
    /** Words added by hand in the learned-words editor. */
    private val manual = HashSet<String>()

    val wordCount: Int get() = uni.size

    @Synchronized
    fun count(word: String): Int = uni[norm(word)]?.count ?: 0

    /** A personal word that counts as known: used [LEARN_AFTER]+ times, or added by hand. */
    @Synchronized
    fun isLearned(word: String): Boolean {
        val k = norm(word)
        return k in manual || (uni[k]?.count ?: 0) >= LEARN_AFTER
    }

    /** How you usually spell it ("Priya", "iPhone"), or null. */
    @Synchronized
    fun spelling(word: String): String? = uni[norm(word)]?.spelling

    @Synchronized
    fun unigramWeight(word: String): Double = uni[norm(word)]?.let { weight(it) } ?: 0.0

    @Synchronized
    fun bigramWeight(prev: String?, word: String): Double =
        if (prev == null) 0.0 else bi[norm(prev) + SEP + norm(word)]?.let { weight(it) } ?: 0.0

    @Synchronized
    fun trigramWeight(prev2: String?, prev1: String?, word: String): Double =
        if (prev2 == null || prev1 == null) 0.0
        else tri[norm(prev2) + SEP + norm(prev1) + SEP + norm(word)]?.let { weight(it) } ?: 0.0

    /** Learned words starting with [prefix] (normalized), as their usual spelling. */
    @Synchronized
    fun learnedWithPrefix(prefix: String, limit: Int = 30): List<String> {
        val p = norm(prefix)
        val out = ArrayList<String>()
        for ((k, s) in sortedWords.subMap(p, true, p + '￿', false)) {
            if (k in manual || s.count >= LEARN_AFTER) out += s.spelling
            if (out.size >= limit) break
        }
        return out
    }

    /** Words that followed [prev1] (and [prev2] + [prev1]) before. */
    @Synchronized
    fun successors(prev2: String?, prev1: String): Set<String> {
        val out = LinkedHashSet<String>()
        if (prev2 != null) nextOf2[norm(prev2) + SEP + norm(prev1)]?.let { out += it }
        nextOf[norm(prev1)]?.let { out += it }
        return out
    }

    /**
     * Record a committed [word] with up to two previous words of context. Use [SENTENCE_START] as
     * the previous word at the start of a sentence.
     */
    @Synchronized
    fun learn(word: String, prev1: String?, prev2: String?) {
        if (word.isBlank()) return
        val now = clock()
        val k = norm(word)
        val u = uni.getOrPut(k) { Stat(0, now, word).also { sortedWords[k] = it } }
        u.count++; u.lastUsed = now
        // A capital at the start of a sentence says nothing about how the word is usually spelled.
        if (u.count == 1 || prev1 != SENTENCE_START || !isSentenceCased(word)) u.spelling = word
        emit(Order.UNI, k, u)
        if (prev1 != null) {
            val p1 = norm(prev1)
            val bk = p1 + SEP + k
            val b = bi.getOrPut(bk) { Stat(0, now, word) }
            b.count++; b.lastUsed = now
            nextOf.getOrPut(p1) { LinkedHashSet() } += k
            emit(Order.BI, bk, b)
            if (prev2 != null) {
                val ctx = norm(prev2) + SEP + p1
                val tk = ctx + SEP + k
                val t = tri.getOrPut(tk) { Stat(0, now, word) }
                t.count++; t.lastUsed = now
                nextOf2.getOrPut(ctx) { LinkedHashSet() } += k
                emit(Order.TRI, tk, t)
            }
        }
    }

    /** Add a word by hand (learned-words editor). */
    @Synchronized
    fun addManual(word: String) {
        val k = norm(word)
        manual += k
        val now = clock()
        val u = uni.getOrPut(k) { Stat(0, now, word).also { sortedWords[k] = it } }
        u.spelling = word
        if (u.count < LEARN_AFTER) u.count = LEARN_AFTER
        emit(Order.UNI, k, u)
    }

    /** Forget a word everywhere: its count and every n-gram containing it. */
    @Synchronized
    fun forget(word: String) {
        val k = norm(word)
        manual -= k
        if (uni.remove(k) != null) listener?.onRemoved(Order.UNI, k)
        sortedWords.remove(k)
        nextOf.remove(k)
        nextOf.values.forEach { it.remove(k) }
        nextOf2.keys.removeAll { it.split(SEP).contains(k) }
        nextOf2.values.forEach { it.remove(k) }
        for ((map, order) in listOf(bi to Order.BI, tri to Order.TRI)) {
            val gone = map.keys.filter { it.split(SEP).contains(k) }
            gone.forEach { map.remove(it); listener?.onRemoved(order, it) }
        }
    }

    @Synchronized
    fun clear() {
        uni.clear(); bi.clear(); tri.clear(); nextOf.clear(); nextOf2.clear(); sortedWords.clear(); manual.clear()
        listener?.onCleared()
    }

    /** Learned personal words that are not in [dictionary] (for the editor). */
    @Synchronized
    fun personalWords(dictionary: Dictionary?): List<Row> = uni.entries
        .filter { (k, s) -> (k in manual || s.count >= LEARN_AFTER) && (dictionary == null || !dictionary.contains(k)) }
        .map { (k, s) -> Row(Order.UNI, k, s.spelling, s.count, s.lastUsed) }
        .sortedByDescending { it.count }

    @Synchronized
    fun rows(): List<Row> = buildList {
        uni.forEach { (k, s) -> add(Row(Order.UNI, k, s.spelling, if (k in manual) -s.count else s.count, s.lastUsed)) }
        bi.forEach { (k, s) -> add(Row(Order.BI, k, s.spelling, s.count, s.lastUsed)) }
        tri.forEach { (k, s) -> add(Row(Order.TRI, k, s.spelling, s.count, s.lastUsed)) }
    }

    /**
     * Load persisted rows (no listener events). A negative unigram count marks a hand-added word.
     * When [merge] is true, counts add up (import); otherwise rows replace what is there (startup).
     */
    @Synchronized
    fun load(rows: Iterable<Row>, merge: Boolean = false) {
        for (r in rows) {
            val count = kotlin.math.abs(r.count)
            val map = when (r.order) { Order.UNI -> uni; Order.BI -> bi; Order.TRI -> tri }
            val existing = map[r.key]
            val stat = if (existing != null && merge) {
                existing.count += count; existing.lastUsed = max(existing.lastUsed, r.lastUsed); existing
            } else Stat(count, r.lastUsed, r.spelling).also { map[r.key] = it }
            when (r.order) {
                Order.UNI -> { sortedWords[r.key] = stat; if (r.count < 0) manual += r.key }
                Order.BI -> r.key.split(SEP).let { if (it.size == 2) nextOf.getOrPut(it[0]) { LinkedHashSet() } += it[1] }
                Order.TRI -> r.key.split(SEP).let {
                    if (it.size == 3) nextOf2.getOrPut(it[0] + SEP + it[1]) { LinkedHashSet() } += it[2]
                }
            }
            if (merge) emit(r.order, r.key, stat)
        }
    }

    private fun emit(order: Order, key: String, s: Stat) {
        val count = if (order == Order.UNI && key in manual) -s.count else s.count
        listener?.onChanged(Row(order, key, s.spelling, count, s.lastUsed))
    }

    /** Count faded by age: half weight after [HALF_LIFE_DAYS], never below 20%. */
    private fun weight(s: Stat): Double {
        val ageDays = (clock() - s.lastUsed).coerceAtLeast(0) / 86_400_000.0
        return s.count * max(0.2, 0.5.pow(ageDays / HALF_LIFE_DAYS))
    }

    private fun isSentenceCased(w: String) = w.length > 1 && w[0].isUpperCase() && w.substring(1).all { !it.isUpperCase() }

    companion object {
        const val LEARN_AFTER = 2
        const val NEVER_CORRECT_AFTER = 3
        const val HALF_LIFE_DAYS = 45.0
        const val SEP = "\u0001"
        const val SENTENCE_START = "<s>"
        fun norm(w: String) = Dictionary.normalize(w)
    }
}
