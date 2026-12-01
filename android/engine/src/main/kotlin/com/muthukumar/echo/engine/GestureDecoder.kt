package com.muthukumar.echo.engine

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Swipe (gesture) typing decoder.
 *
 * Follows the SHARK² idea also used by FlorisBoard's StatisticalGlideTypingClassifier (Apache-2.0):
 * every candidate word has an ideal path through its key centres. The swipe is compared with that
 * path on two channels, then combined with the shared language model score:
 *
 * - **location:** mean distance between matching points of the two paths (in key widths);
 * - **shape:** the same after both paths are scaled to a unit box, so size and offset don't matter;
 * - **coverage:** every letter of the word must be passed close by, which separates "tomorrow"
 *   from "tow".
 *
 * Candidates are pruned by the keys near the start and end of the swipe, so only a few thousand
 * words are measured per gesture.
 */
class GestureDecoder(private val dict: Dictionary, private val minFreq: Int = 1) {

    data class Point(val x: Float, val y: Float)

    /** Key centres in the same units as the swipe points (pixels on the device). */
    class Geometry(val centers: Map<Char, Point>, val keyWidth: Float)

    /** Words usable by swipe, bucketed by (first letter, last letter) of their letters-only form (CSR). */
    private val bucketStart: IntArray
    private val bucketWords: IntArray

    init {
        val pre = dict.gestureBucketStart
        if (pre != null && minFreq <= 1) {
            bucketStart = pre
            bucketWords = dict.gestureBucketWords!!
        } else {
            // Small test dictionaries: build the buckets here (the bundled file has them ready).
            val bestForKey = HashMap<String, Int>()
            for (i in 0 until dict.size) {
                if (dict.isOffensive(i) || dict.freq(i) < minFreq) continue
                val k = lettersOnly(dict.words[i]) ?: continue
                if (k.length < 2) continue
                val old = bestForKey[k]
                if (old == null || dict.freq(old) < dict.freq(i)) bestForKey[k] = i
            }
            val lists = Array(26 * 26) { ArrayList<Int>() }
            for ((k, i) in bestForKey) lists[(k[0] - 'a') * 26 + (k[k.length - 1] - 'a')] += i
            bucketStart = IntArray(lists.size + 1)
            for (j in lists.indices) bucketStart[j + 1] = bucketStart[j] + lists[j].size
            bucketWords = lists.flatMap { it }.toIntArray()
        }
    }

    /**
     * Decode a swipe. [extraWords] are personal learned words (not in the dictionary) to consider;
     * [lm] is the shared language model score for a word in the current context.
     */
    fun decode(
        points: List<Point>,
        geo: Geometry,
        lm: (String) -> Double,
        extraWords: Collection<String> = emptyList(),
        limit: Int = 5,
    ): List<Candidate> {
        if (points.size < 2) return emptyList()
        val kw = geo.keyWidth
        val gestureLen = pathLength(points)
        if (gestureLen < kw * 0.6f) return emptyList()
        val g = resample(points, N)
        val gDense = resample(points, N_DENSE)
        val gNorm = normalize(g)
        val start = points.first()
        val end = points.last()
        val starts = nearKeys(start, geo, START_RADIUS)
        val ends = nearKeys(end, geo, END_RADIUS)

        val scored = ArrayList<Candidate>()
        fun consider(word: String, key: String) {
            val path = idealPath(key, geo) ?: return
            val idealLen = pathLength(path)
            // Short words (e.g. "to", "we") have short ideal paths: compare lengths only when it matters.
            if (idealLen > kw * 1.5f) {
                val ratio = gestureLen / idealLen
                if (ratio < 0.5f || ratio > 2.4f) return
            }
            // Coverage: each distinct key of the word must be passed close by, in order-agnostic form.
            var coverage = 0f
            for (p in path) {
                var best = Float.MAX_VALUE
                for (q in gDense) { val d = dist(p, q); if (d < best) best = d }
                val norm = best / kw
                if (norm > COVER_REJECT) return
                if (norm > COVER_FREE) coverage += (norm - COVER_FREE)
            }
            val ideal = resample(path, N)
            var loc = 0f
            for (i in 0 until N) loc += dist(ideal[i], g[i])
            loc /= N * kw
            val iNorm = normalize(ideal)
            var shape = 0f
            for (i in 0 until N) shape += dist(iNorm[i], gNorm[i])
            shape /= N
            val geomScore = -(loc / SIGMA_LOC).let { it * it } / 2 - (shape / SIGMA_SHAPE).let { it * it } / 2 - COVER_WEIGHT * coverage
            scored += Candidate(word, geomScore + LM_WEIGHT * lm(word), Candidate.Kind.GESTURE)
        }

        for (s in starts) for (e in ends) {
            val bucket = (s - 'a') * 26 + (e - 'a')
            for (j in bucketStart[bucket] until bucketStart[bucket + 1]) {
                val w = dict.words[bucketWords[j]]
                consider(w, lettersOnly(w) ?: continue)
            }
        }
        for (w in extraWords) {
            val k = lettersOnly(w) ?: continue
            if (k.length >= 2 && k[0] in starts && k[k.length - 1] in ends) consider(w, k)
        }
        return scored.sortedByDescending { it.score }.distinctBy { it.word.lowercase() }.take(limit)
    }

    private fun nearKeys(p: Point, geo: Geometry, radius: Float): Set<Char> {
        val out = HashSet<Char>()
        var nearest = 'a'
        var nd = Float.MAX_VALUE
        for ((c, k) in geo.centers) {
            val d = dist(p, k) / geo.keyWidth
            if (d <= radius) out += c
            if (d < nd) { nd = d; nearest = c }
        }
        out += nearest
        return out
    }

    private fun idealPath(key: String, geo: Geometry): List<Point>? {
        val out = ArrayList<Point>(key.length)
        var last = '\u0000'
        for (c in key) {
            if (c == last) continue
            out += geo.centers[c] ?: return null
            last = c
        }
        // A word on a single key ("ss") has no path; give it a tiny one so it can still match a tap-like swipe.
        if (out.size == 1) out += Point(out[0].x + 0.01f, out[0].y)
        return out
    }

    companion object {
        const val N = 48
        const val N_DENSE = 96
        const val START_RADIUS = 1.1f
        const val END_RADIUS = 1.1f
        const val COVER_FREE = 0.55f
        const val COVER_REJECT = 1.25f
        const val COVER_WEIGHT = 4.0f
        const val SIGMA_LOC = 0.42f
        const val SIGMA_SHAPE = 0.09f
        const val LM_WEIGHT = 0.45

        /** "don't" → "dont"; null when the word has letters outside a–z. */
        fun lettersOnly(word: String): String? {
            val sb = StringBuilder(word.length)
            for (ch in word) {
                val c = FuzzyMatcher.stripAccent(ch.lowercaseChar())
                when {
                    c in 'a'..'z' -> sb.append(c)
                    c == '\'' || c == '-' || c == '.' || c == '’' -> {}
                    else -> return null
                }
            }
            return sb.toString()
        }

        fun pathLength(p: List<Point>): Float {
            var l = 0f
            for (i in 1 until p.size) l += dist(p[i - 1], p[i])
            return l
        }

        fun dist(a: Point, b: Point): Float = hypot(a.x - b.x, a.y - b.y)

        /** [n] points spaced evenly along the path. */
        fun resample(p: List<Point>, n: Int): List<Point> {
            val total = pathLength(p)
            if (total <= 0f) return List(n) { p.first() }
            val step = total / (n - 1)
            val out = ArrayList<Point>(n)
            out += p.first()
            var acc = 0f
            var prev = p.first()
            var i = 1
            while (i < p.size && out.size < n - 1) {
                val cur = p[i]
                val d = dist(prev, cur)
                if (acc + d >= step && d > 0f) {
                    val t = (step - acc) / d
                    val q = Point(prev.x + t * (cur.x - prev.x), prev.y + t * (cur.y - prev.y))
                    out += q
                    prev = q
                    acc = 0f
                } else {
                    acc += d
                    prev = cur
                    i++
                }
            }
            while (out.size < n) out += p.last()
            return out
        }

        /** Centre on the centroid and scale so the larger side of the bounding box is 1. */
        fun normalize(p: List<Point>): List<Point> {
            var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
            var cx = 0f; var cy = 0f
            for (q in p) { minX = min(minX, q.x); maxX = max(maxX, q.x); minY = min(minY, q.y); maxY = max(maxY, q.y); cx += q.x; cy += q.y }
            cx /= p.size; cy /= p.size
            val s = max(max(maxX - minX, maxY - minY), 1e-3f)
            return p.map { Point((it.x - cx) / s, (it.y - cy) / s) }
        }
    }
}
