package com.muthukumar.echo.engine

import com.muthukumar.echo.engine.GestureDecoder.Point
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class GestureDecoderTest {
    private val dict = TestData.dict
    private val layout = Layouts.qwerty()
    private val kw = 100f
    private val rowH = 145f // keys are taller than wide, as on the phone
    private val geo = GestureDecoder.Geometry(
        layout.keys.filter { it.isLetter }.associate { it.text[0] to Point(it.cx * kw, it.cy * rowH) }, kw,
    )
    private val decoder = GestureDecoder(dict)

    /** A believable human swipe: off-centre anchors, a smooth curve, uneven speed and jitter. */
    private fun synth(word: String, rnd: Random): List<Point> {
        val key = GestureDecoder.lettersOnly(word)!!
        val anchors = ArrayList<Point>()
        var last = ' '
        for (c in key) {
            if (c == last) continue
            last = c
            val k = geo.centers.getValue(c)
            anchors += Point(
                k.x + (rnd.nextGaussian() * 0.2 * kw).coerceIn(-0.42 * kw, 0.42 * kw).toFloat(),
                k.y + (rnd.nextGaussian() * 0.2 * rowH).coerceIn(-0.42 * rowH, 0.42 * rowH).toFloat(),
            )
        }
        if (anchors.size == 1) anchors += Point(anchors[0].x + 0.3f * kw, anchors[0].y)
        val out = ArrayList<Point>()
        for (i in 0 until anchors.size - 1) {
            val p0 = anchors.getOrElse(i - 1) { anchors[i] }
            val p1 = anchors[i]
            val p2 = anchors[i + 1]
            val p3 = anchors.getOrElse(i + 2) { p2 }
            val steps = 6 + rnd.nextInt(10)
            for (s in 0 until steps) {
                val t = s.toFloat() / steps
                val t2 = t * t
                val t3 = t2 * t
                fun cr(a: Float, b: Float, c: Float, d: Float) =
                    0.5f * (2 * b + (-a + c) * t + (2 * a - 5 * b + 4 * c - d) * t2 + (-a + 3 * b - 3 * c + d) * t3)
                out += Point(
                    cr(p0.x, p1.x, p2.x, p3.x) + (rnd.nextGaussian() * 0.03 * kw).toFloat(),
                    cr(p0.y, p1.y, p2.y, p3.y) + (rnd.nextGaussian() * 0.03 * kw).toFloat(),
                )
            }
        }
        out += anchors.last()
        return out
    }

    private fun Random.nextGaussian(): Double {
        // Box-Muller
        val u = nextDouble(1e-9, 1.0)
        val v = nextDouble()
        return kotlin.math.sqrt(-2 * kotlin.math.ln(u)) * kotlin.math.cos(2 * Math.PI * v)
    }

    /** The 500 most frequent plain lowercase words with at least two letters. */
    private fun commonWords(n: Int): List<String> = (0 until dict.size)
        .asSequence()
        .filter { val w = dict.words[it]; w.length >= 2 && w.all { c -> c in 'a'..'z' || c == '\'' } && !dict.isOffensive(it) }
        .sortedByDescending { dict.freq(it) }
        .map { dict.words[it] }
        .distinctBy { GestureDecoder.lettersOnly(it) }
        .take(n)
        .toList()

    @Test fun `top-1 accuracy on 500 common words is at least 85 percent`() {
        val predictor = Predictor(dict, UserHistory())
        val rnd = Random(42)
        val words = commonWords(500)
        assertEquals(500, words.size)
        val misses = ArrayList<String>()
        val t0 = System.nanoTime()
        for (w in words) {
            val got = decoder.decode(synth(w, rnd), geo, { predictor.lm(it, null, null) }).firstOrNull()?.word
            if (!w.equals(got, ignoreCase = true)) misses += "$w→$got"
        }
        val ms = (System.nanoTime() - t0) / 1e6 / words.size
        val acc = 1.0 - misses.size / words.size.toDouble()
        println("swipe top-1 = ${"%.1f".format(acc * 100)}% (${misses.size} misses), ${"%.1f".format(ms)} ms/word")
        println("misses: ${misses.take(60)}")
        assertTrue("accuracy $acc", acc >= 0.85)
    }

    @Test fun `personal words can be swiped`() {
        val history = UserHistory()
        repeat(2) { history.learn("illa", "da", null) }
        val predictor = Predictor(dict, history)
        val rnd = Random(7)
        var hits = 0
        repeat(10) {
            val got = decoder.decode(synth("illa", rnd), geo, { predictor.lm(it, null, null) }, history.personalWords(dict).map { it.spelling })
            if (got.firstOrNull()?.word == "illa") hits++
        }
        assertTrue("hits $hits", hits >= 8)
    }

    @Test fun `alternatives are returned for the strip`() {
        val predictor = Predictor(dict, UserHistory())
        val got = decoder.decode(synth("tomorrow", Random(1)), geo, { predictor.lm(it, null, null) })
        assertEquals("tomorrow", got.first().word)
        assertTrue(got.size >= 3)
    }
}
