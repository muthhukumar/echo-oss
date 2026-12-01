package com.muthukumar.echo.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DictionaryTest {
    private val d = TestData.dict

    @Test fun `loads the bundled word list`() {
        assertTrue(d.size > 150_000)
        assertTrue(d.contains("the"))
        assertTrue(d.contains("Receive"))
        assertFalse(d.contains("recieve"))
    }

    @Test fun `exact lookup prefers the most frequent spelling`() {
        assertEquals("I", d.words[d.lookup("i")])
    }

    @Test fun `completions are ordered by frequency and match the prefix`() {
        val c = d.completions("tom", 10).map { d.words[it] }
        assertTrue(c.toString(), "tomorrow" in c)
        assertTrue(c.all { it.lowercase().startsWith("tom") })
        val freqs = d.completions("th", 20).map { d.freq(it) }
        assertEquals(freqs.sortedDescending(), freqs)
        assertEquals("the", d.words[d.completions("th", 1).single()])
    }

    @Test fun `bundled bigrams give next words`() {
        val after = d.bigramsAfter("thank").map { d.words[it.first] }
        assertTrue(after.toString(), "you" in after)
    }

    @Test fun `small in-memory dictionary works the same`() {
        val small = Dictionary.of(mapOf("hello" to 200, "help" to 180, "Hello" to 10), listOf(Triple("hello", "help", 3)))
        assertEquals(listOf("hello", "help"), small.completions("hel", 5).map { small.words[it] }.distinct().take(2))
        assertEquals(3, small.bigramStrength("hello", "help"))
    }
}
