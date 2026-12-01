package com.muthukumar.echo.engine

import java.io.File

/** The real bundled dictionary, loaded once for all tests. */
object TestData {
    val dict: Dictionary by lazy {
        val path = System.getProperty("echo.dict") ?: "../ime/src/main/assets/dict/en_main.ecd"
        File(path).inputStream().use { Dictionary.load(it) }
    }

    /** A clock you can move forward. */
    class Clock(var now: Long = 1_800_000_000_000L) : () -> Long {
        override fun invoke() = now
        fun advanceDays(d: Int) { now += d * 86_400_000L }
    }
}
