package com.muthukumar.echo.engine

import java.io.InputStream
import java.nio.ByteBuffer

/** All spellings in one UTF-8 blob; a String is only made when a word is read. */
class WordList(private val blob: ByteArray, private val offsets: IntArray) {
    val size: Int get() = offsets.size - 1
    operator fun get(i: Int): String = String(blob, offsets[i], offsets[i + 1] - offsets[i], Charsets.UTF_8)
    val indices: IntRange get() = 0 until size

    companion object {
        fun of(words: List<String>): WordList {
            val bytes = words.map { it.toByteArray(Charsets.UTF_8) }
            val offsets = IntArray(words.size + 1)
            for (i in bytes.indices) offsets[i + 1] = offsets[i] + bytes[i].size
            val blob = ByteArray(offsets.last())
            for (i in bytes.indices) bytes[i].copyInto(blob, offsets[i])
            return WordList(blob, offsets)
        }
    }
}

/**
 * The bundled English dictionary: words with a log-scale frequency (0..255) and the AOSP bigrams.
 *
 * Words are looked up by a normalized key (lowercase, accents kept) through a compact array trie.
 * Each trie node knows the highest frequency below it, so top-k completions are a best-first walk
 * that touches only a few hundred nodes even for one-letter prefixes.
 *
 * The file format is written by `shared/wordlist/build_dict.py`.
 */
class Dictionary private constructor(
    /** Every spelling, e.g. "us" and "US" are two entries. */
    val words: WordList,
    private val freq: ByteArray,
    private val flags: ByteArray,
    private val bigramStart: IntArray,
    private val bigramTarget: IntArray,
    private val bigramStrength: ByteArray,
) {
    /** Swipe candidates bucketed by (first letter, last letter): CSR offsets and word indices. */
    internal var gestureBucketStart: IntArray? = null
        private set
    internal var gestureBucketWords: IntArray? = null
        private set

    val size: Int get() = words.size

    // ---- trie (read from the file, or built for small test dictionaries) ----
    private var nodeCount = 0
    private var childStart = IntArray(0)   // index into childList for node
    private var childCount = IntArray(0)
    private var childList = IntArray(0)    // node ids, sorted by char
    private var nodeChar = CharArray(0)
    private var nodeMax = ByteArray(0)     // max freq in subtree (unsigned)
    private var nodeWords = IntArray(0)    // first entry in wordsByNode, or -1
    private var nodeWordCount = IntArray(0)
    private var wordsByNode = IntArray(0)  // word indices, best first, grouped per terminal node

    fun freq(index: Int): Int = freq[index].toInt() and 0xFF
    fun isOffensive(index: Int): Boolean = (flags[index].toInt() and 1) != 0

    /** True when [word] is a dictionary word, ignoring case. */
    fun contains(word: String): Boolean = nodeFor(normalize(word)) >= 0

    /** Best (most frequent) spelling for this key, or -1. */
    fun lookup(word: String): Int {
        val node = nodeFor(normalize(word)).takeIf { it >= 0 } ?: return -1
        return wordsByNode[nodeWords[node]]
    }

    /** Frequency of the best spelling of [word], or 0 when unknown. */
    fun frequencyOf(word: String): Int = lookup(word).let { if (it < 0) 0 else freq(it) }

    /** Next-word candidates from the bundled bigrams, as (word index, strength 1..3). */
    fun bigramsAfter(word: String): List<Pair<Int, Int>> {
        val out = ArrayList<Pair<Int, Int>>(4)
        val node = nodeFor(normalize(word)).takeIf { it >= 0 } ?: return out
        for (k in 0 until nodeWordCount[node]) {
            val w = wordsByNode[nodeWords[node] + k]
            for (i in bigramStart[w] until bigramStart[w + 1]) out += bigramTarget[i] to bigramStrength[i].toInt()
        }
        return out
    }

    fun bigramStrength(prev: String, word: String): Int {
        val target = normalize(word)
        var best = 0
        for ((w, s) in bigramsAfter(prev)) if (normalize(words[w]) == target && s > best) best = s
        return best
    }

    /**
     * Up to [limit] words starting with [prefix], most frequent first. Offensive words are skipped.
     */
    fun completions(prefix: String, limit: Int): List<Int> {
        var node = 0
        for (c in normalize(prefix)) {
            node = child(node, c)
            if (node < 0) return emptyList()
        }
        // Best-first over subtrees by their max frequency.
        val out = ArrayList<Int>(limit)
        val heap = java.util.PriorityQueue<Long>(64, compareByDescending { it ushr 32 })
        fun push(n: Int, priority: Int) { heap.add((priority.toLong() shl 32) or n.toLong()) }
        // Entries: either a node (expand) or a word (emit). Words are encoded with node id | 1 shl 31.
        push(node, unsigned(nodeMax[node]))
        while (heap.isNotEmpty() && out.size < limit) {
            val e = heap.poll()
            val id = (e and 0xFFFFFFFFL).toInt()
            if (id < 0) { // a word
                val w = id and 0x7FFFFFFF
                if (!isOffensive(w)) out += w
                continue
            }
            val n = id
            if (nodeWords[n] >= 0) {
                for (k in 0 until nodeWordCount[n]) {
                    val w = wordsByNode[nodeWords[n] + k]
                    heap.add((freq(w).toLong() shl 32) or ((w or Int.MIN_VALUE).toLong() and 0xFFFFFFFFL))
                }
            }
            for (k in 0 until childCount[n]) {
                val c = childList[childStart[n] + k]
                push(c, unsigned(nodeMax[c]))
            }
        }
        return out
    }

    /** All spellings stored under [key] (normalized). */
    fun spellings(key: String): List<Int> {
        val node = nodeFor(normalize(key)).takeIf { it >= 0 } ?: return emptyList()
        return (0 until nodeWordCount[node]).map { wordsByNode[nodeWords[node] + it] }
    }

    // ---- trie access for fuzzy search (Autocorrect) ----
    internal val root: Int get() = 0
    internal fun childrenOf(node: Int): IntRange = childStart[node] until childStart[node] + childCount[node]
    internal fun childAt(slot: Int): Int = childList[slot]
    internal fun charOf(node: Int): Char = nodeChar[node]
    internal fun maxFreqOf(node: Int): Int = unsigned(nodeMax[node])
    internal fun bestWordAt(node: Int): Int = if (nodeWords[node] < 0) -1 else wordsByNode[nodeWords[node]]

    private fun child(node: Int, c: Char): Int {
        var lo = childStart[node]
        var hi = lo + childCount[node] - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val ch = nodeChar[childList[mid]]
            when {
                ch < c -> lo = mid + 1
                ch > c -> hi = mid - 1
                else -> return childList[mid]
            }
        }
        return -1
    }

    private fun buildTrie() {
        val n = words.size
        val keys = Array(n) { normalize(words[it]) }
        // The file is already sorted by (lowercase, spelling); sort defensively if it is not.
        var order = IntArray(n) { it }
        val sorted = (1 until n).all { keys[it - 1] <= keys[it] }
        if (!sorted) order = order.sortedWith(compareBy { keys[it] }).toIntArray()
        // Group equal keys; inside a group put the most frequent spelling first.
        val uk = ArrayList<String>(n)
        val ukStart = IntArray(n + 1)
        var i = 0
        var g = 0
        while (i < n) {
            var j = i + 1
            while (j < n && keys[order[j]] == keys[order[i]]) j++
            if (j - i > 1) {
                val grp = order.copyOfRange(i, j).sortedByDescending { freq(it) }
                for (k in grp.indices) order[i + k] = grp[k]
            }
            uk += keys[order[i]]; ukStart[g++] = i
            i = j
        }
        ukStart[g] = n
        wordsByNode = order

        val capacity = uk.sumOf { it.length } + 1
        childStart = IntArray(capacity); childCount = IntArray(capacity); nodeChar = CharArray(capacity)
        nodeMax = ByteArray(capacity); nodeWords = IntArray(capacity) { -1 }; nodeWordCount = IntArray(capacity)
        childList = IntArray(capacity)
        nodeCount = 1
        var slot = 0

        fun build(node: Int, lo0: Int, hi: Int, depth: Int): Int {
            var lo = lo0
            var m = 0
            if (lo < hi && uk[lo].length == depth) {
                nodeWords[node] = ukStart[lo]; nodeWordCount[node] = ukStart[lo + 1] - ukStart[lo]
                for (k in ukStart[lo] until ukStart[lo + 1]) {
                    val w = wordsByNode[k]
                    if (!isOffensive(w) && freq(w) > m) m = freq(w)
                }
                lo++
            }
            var groups = 0
            var a = lo
            while (a < hi) { val c = uk[a][depth]; var b = a + 1; while (b < hi && uk[b][depth] == c) b++; groups++; a = b }
            childStart[node] = slot; childCount[node] = groups
            val base = slot
            slot += groups
            a = lo
            var k = 0
            while (a < hi) {
                val c = uk[a][depth]
                var b = a + 1
                while (b < hi && uk[b][depth] == c) b++
                val child = nodeCount++
                nodeChar[child] = c
                childList[base + k++] = child
                val cm = build(child, a, b, depth + 1)
                if (cm > m) m = cm
                a = b
            }
            nodeMax[node] = m.toByte()
            return m
        }
        build(0, 0, uk.size, 0)
    }

    private fun nodeFor(key: String): Int {
        var node = 0
        for (c in key) { node = child(node, c); if (node < 0) return -1 }
        return if (nodeWords[node] >= 0) node else -1
    }

    companion object {
        fun normalize(word: String): String = word.lowercase()
        private fun unsigned(b: Byte) = b.toInt() and 0xFF

        /**
         * Read an ECD2 file: everything is stored as flat big-endian arrays, so loading is a few
         * bulk copies with no per-word work (fast even before the app is compiled ahead of time).
         */
        fun load(input: InputStream): Dictionary {
            val bytes = input.readBytes()
            val bb = ByteBuffer.wrap(bytes)
            val magic = ByteArray(4).also { bb.get(it) }
            require(String(magic, Charsets.US_ASCII) == "ECD2") { "not an Echo dictionary (ECD2)" }
            val version = bb.int
            require(version == 2) { "unsupported dictionary version $version" }
            val n = bb.int; val b = bb.int; val t = bb.int; val blobLen = bb.int; val g = bb.int
            fun ints(count: Int) = IntArray(count).also { bb.asIntBuffer().get(it); bb.position(bb.position() + count * 4) }
            fun raw(count: Int) = ByteArray(count).also { bb.get(it) }
            val offsets = ints(n + 1)
            val blob = raw(blobLen)
            val freq = raw(n)
            val flags = raw(n)
            val childStart = ints(t); val childCount = ints(t); val childList = ints(t)
            val nodeChar = CharArray(t).also { bb.asCharBuffer().get(it); bb.position(bb.position() + t * 2) }
            val nodeMax = raw(t)
            val nodeWords = ints(t); val nodeWordCount = ints(t); val wordsByNode = ints(n)
            val bStart = ints(n + 1); val bTarget = ints(b); val bStrength = raw(b)
            val gStart = ints(26 * 26 + 1); val gWords = ints(g)
            return Dictionary(WordList(blob, offsets), freq, flags, bStart, bTarget, bStrength).also {
                it.nodeCount = t
                it.childStart = childStart; it.childCount = childCount; it.childList = childList
                it.nodeChar = nodeChar; it.nodeMax = nodeMax; it.nodeWords = nodeWords
                it.nodeWordCount = nodeWordCount; it.wordsByNode = wordsByNode
                it.gestureBucketStart = gStart; it.gestureBucketWords = gWords
            }
        }

        /** A small in-memory dictionary, for tests. */
        fun of(entries: Map<String, Int>, bigrams: List<Triple<String, String, Int>> = emptyList()): Dictionary {
            val sorted = entries.keys.sortedWith(compareBy({ it.lowercase() }, { it }))
            val idx = sorted.withIndex().associate { it.value to it.index }
            val pairs = bigrams.mapNotNull { (a, c, s) -> val i = idx[a]; val j = idx[c]; if (i == null || j == null) null else Triple(i, j, s) }
                .sortedWith(compareBy({ it.first }, { it.second }))
            val start = IntArray(sorted.size + 1)
            for (p in pairs) start[p.first + 1]++
            for (i in sorted.indices) start[i + 1] += start[i]
            return Dictionary(
                WordList.of(sorted),
                ByteArray(sorted.size) { entries.getValue(sorted[it]).toByte() },
                ByteArray(sorted.size),
                start,
                IntArray(pairs.size) { pairs[it].second },
                ByteArray(pairs.size) { pairs[it].third.toByte() },
            ).also { it.buildTrie() }
        }
    }
}
