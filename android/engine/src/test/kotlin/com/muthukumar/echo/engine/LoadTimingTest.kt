package com.muthukumar.echo.engine

import org.junit.Test
import java.io.File

/** Prints load and suggestion timings (no assertions); handy when tuning on the JVM. */
class LoadTimingTest {
    @Test fun timing() {
        val f = File(System.getProperty("echo.dict"))
        val t0 = System.nanoTime()
        val d = f.inputStream().use { Dictionary.load(it) }
        val t1 = System.nanoTime()
        println("load ${(t1 - t0) / 1_000_000} ms")
        val p = Predictor(d, UserHistory())
        val words = listOf("recieve", "teh", "definately", "tomorow", "becuase", "wich", "freind", "seperate", "occured", "untill")
        repeat(3) { p.suggest(words[it], "the", null) } // warm up
        val t2 = System.nanoTime()
        repeat(20) { for (w in words) for (i in 1..w.length) p.suggest(w.substring(0, i), "the", null) }
        val n = 20 * words.sumOf { it.length }
        println("suggest: ${"%.2f".format((System.nanoTime() - t2) / 1e6 / n)} ms per keystroke")
    }
}
